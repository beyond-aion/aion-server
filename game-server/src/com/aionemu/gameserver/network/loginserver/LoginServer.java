package com.aionemu.gameserver.network.loginserver;

import java.net.SocketException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.commons.network.netty.NettyPipeline;
import com.aionemu.commons.network.netty.NettyServer;
import com.aionemu.gameserver.configs.administration.AdminConfig;
import com.aionemu.gameserver.configs.administration.CommandsConfig;
import com.aionemu.gameserver.configs.main.CustomConfig;
import com.aionemu.gameserver.configs.main.SecurityConfig;
import com.aionemu.gameserver.configs.network.NetworkConfig;
import com.aionemu.gameserver.model.account.Account;
import com.aionemu.gameserver.model.account.AccountTime;
import com.aionemu.gameserver.model.account.PlayerAccountData;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.player.PlayerCommonData;
import com.aionemu.gameserver.network.BannedMacManager;
import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.serverpackets.SM_L2AUTH_LOGIN_CHECK;
import com.aionemu.gameserver.network.aion.serverpackets.SM_LAUNCHER_ARGS;
import com.aionemu.gameserver.network.aion.serverpackets.SM_RECONNECT_KEY;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.network.loginserver.LoginServerConnection.State;
import com.aionemu.gameserver.network.loginserver.serverpackets.*;
import com.aionemu.gameserver.services.AccountService;
import com.aionemu.gameserver.services.ban.HDDBanService;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.world.World;

import io.netty.channel.ChannelFuture;

/**
 * Utility class for connecting GameServer to LoginServer.
 * 
 * @author -Nemesiss-
 */
public class LoginServer {

	private static final Logger log = LoggerFactory.getLogger(LoginServer.class);
	/**
	 * Size of the HDD serial columns of the login server's database. Real serials are at most 20 characters, 82 in the hexadecimal form of
	 * {@code CM_MAC_ADDRESS}.
	 */
	private static final int MAX_HDD_SERIAL_LENGTH = 100;

	/**
	 * The login request of each client that hasn't been authenticated yet. All login request fields are guarded by this instance.
	 */
	private final Map<AionConnection, LoginRequest> loginRequests = new HashMap<>();
	/**
	 * The request of each account that the login server is checking right now. Its answer only names the account, so there is never more than one
	 * request per account at the login server, and the answer goes to the client that sent it.
	 */
	private final Map<Integer, LoginRequest> checkedRequests = new HashMap<>();
	/**
	 * When the requests in {@link #checkedRequests} were sent. The login server answers within milliseconds, a request without answer after
	 * {@link #CHECK_TIMEOUT_NANOS} was lost (e.g. the login server failed to write the answer) and must not keep the account blocked.
	 */
	private final Map<Integer, Long> checkStartNanos = new HashMap<>();
	private static final long CHECK_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(20);
	/**
	 * Requests for an account whose previous request is still being checked, in the order they came in.
	 */
	private final Map<Integer, Deque<LoginRequest>> waitingRequests = new HashMap<>();
	private final Map<Integer, AionConnection> loggedInAccounts = new ConcurrentHashMap<>();
	/**
	 * Clients whose account the login server accepted and that is being loaded from the database. A kick or a lost link has to reach them too, and the
	 * next request of the account waits until they are logged in or given up.
	 */
	private final Map<Integer, AionConnection> loadingAccounts = new ConcurrentHashMap<>();
	/**
	 * Set to null by whichever thread notices that the link is gone, while packet threads send over it. So every use reads it once: reading it
	 * again after a null check throws a NullPointerException now and then.
	 */
	private volatile LoginServerConnection lsCon = null;
	private NettyServer nettyServer = null;
	private int gameServerCount = 1;

	public static LoginServer getInstance() {
		return SingletonHolder.instance;
	}

	/**
	 * Prevent instantiation.
	 */
	private LoginServer() {
	}

	public void connect(NettyServer nettyServer) {
		if (nettyServer.isShuttingDown()) // a retry that came due after the network was shut down
			return;
		if (lsCon != null)
			throw new IllegalStateException("Login server is already connected.");

		this.nettyServer = nettyServer;
		nettyServer.connect(NetworkConfig.LOGIN_ADDRESS, channel -> {
			lsCon = new LoginServerConnection(channel);
			NettyPipeline.init(channel, lsCon, 0xFFFF);
		}).addListener((ChannelFuture future) -> {
			if (future.isSuccess())
				return;
			lsCon = null;
			if (nettyServer.isShuttingDown()) // the shutdown aborted the attempt
				return;
			int delay;
			if (future.cause() instanceof SocketException) {
				delay = 10;
				log.info("Could not connect to login server at {}, trying again in {} seconds", NetworkConfig.LOGIN_ADDRESS, delay);
			} else {
				delay = 60;
				log.error("Could not connect to login server at {}, trying again in {} seconds", NetworkConfig.LOGIN_ADDRESS, delay, future.cause());
			}
			ThreadPoolManager.getInstance().schedule(() -> connect(nettyServer), delay * 1000);
		});
	}

	/**
	 * When disconnecting we have to close all pending login requests to notify their clients.
	 */
	public void disconnect() {
		LoginServerConnection lsCon = this.lsCon;
		if (lsCon != null) {
			lsCon.close();
			this.lsCon = null;
		}
		synchronized (this) {
			for (AionConnection client : loginRequests.keySet())
				client.close();
			loadingAccounts.values().forEach(AionConnection::close); // the login server forgets them, so they must not log in after loading
			loginRequests.clear();
			checkedRequests.clear();
			checkStartNanos.clear();
			waitingRequests.clear();
		}
	}

	public void reconnect() {
		LoginServerConnection lsCon = this.lsCon;
		if (lsCon == null)
			return;
		int delay = lsCon.getState() == State.AUTHED ? 5 : 15;
		disconnect();
		log.info("Reconnecting to login server in {} seconds", delay);
		ThreadPoolManager.getInstance().schedule(() -> connect(nettyServer), delay * 1000);
	}

	public boolean isUp() {
		LoginServerConnection lsCon = this.lsCon;
		return lsCon != null && lsCon.getState() == State.AUTHED && !lsCon.isClosing();
	}

	/**
	 * Notify that client is disconnected - we must clear waiting request to LoginServer if any to prevent leaks. Also notify LoginServer that this
	 * account is no longer on GameServer side.
	 */
	public synchronized void onDisconnect(AionConnection connection) {
		LoginRequest loginRequest = loginRequests.remove(connection);
		if (loginRequest != null) {
			Deque<LoginRequest> waiting = waitingRequests.get(loginRequest.accountId());
			if (waiting != null && waiting.remove(loginRequest) && waiting.isEmpty())
				waitingRequests.remove(loginRequest.accountId());
			// a request that the login server is checking stays, its answer has to be handled (see accountAuthenticationResponse)
		}
		// a client that was replaced by a newer login of the same account must not log out the newer one
		Account account = connection.getAccount();
		if (account != null && loggedInAccounts.remove(account.getId(), connection))
			notifyAboutAccountDisconnection(account.getId());
	}

	public void setGameServerCount(int gameServerCount) {
		this.gameServerCount = gameServerCount;
	}

	public int getGameServerCount() {
		return gameServerCount;
	}

	/**
	 * Remembers the account and session key the client wants to log in with. A client can ask for one account only.
	 */
	public synchronized void registerLoginRequest(int accountId, AionConnection client, int loginOk, int playOk1, int playOk2) {
		if (client.isClosing())
			return;
		if (loginRequests.putIfAbsent(client, new LoginRequest(accountId, client, new SM_ACCOUNT_AUTH(accountId, loginOk, playOk1, playOk2))) != null) {
			log.warn("{} sent a second login request (modified client), disconnecting", client);
			client.close(new SM_L2AUTH_LOGIN_CHECK(false, null));
		}
	}

	/**
	 * Starts authentication procedure of this client - LoginServer will send response with information about account name if authentication is ok.
	 */
	public synchronized void authenticateClient(AionConnection client) {
		LoginRequest loginRequest = loginRequests.get(client);
		if (loginRequest == null || checkedRequests.get(loginRequest.accountId()) == loginRequest)
			return;
		if (!isUp()) {
			loginRequests.remove(client);
			client.close(new SM_L2AUTH_LOGIN_CHECK(false, null)); // disconnect this client since authentication will not happen
		} else if (loadingAccounts.containsKey(loginRequest.accountId())
			|| checkedRequests.containsKey(loginRequest.accountId()) && !isCheckLost(loginRequest.accountId())) {
			Deque<LoginRequest> waiting = waitingRequests.computeIfAbsent(loginRequest.accountId(), _ -> new ArrayDeque<>());
			if (!waiting.contains(loginRequest))
				waiting.add(loginRequest);
		} else {
			startCheck(loginRequest);
		}
	}

	private void startCheck(LoginRequest loginRequest) {
		checkedRequests.put(loginRequest.accountId(), loginRequest);
		checkStartNanos.put(loginRequest.accountId(), System.nanoTime());
		sendPacket(loginRequest.lsAuthRequest()); // if the link broke just now, its reconnect closes the client
	}

	/**
	 * @return True if the login server didn't answer the request of the account in time. Its client is closed then.
	 */
	private boolean isCheckLost(int accountId) {
		if (System.nanoTime() - checkStartNanos.get(accountId) < CHECK_TIMEOUT_NANOS)
			return false;
		LoginRequest lost = checkedRequests.remove(accountId);
		checkStartNanos.remove(accountId);
		loginRequests.remove(lost.connection());
		log.warn("The login server didn't answer the login check of account {} for {}", accountId, lost.connection());
		lost.connection().close(new SM_L2AUTH_LOGIN_CHECK(false, null));
		return true;
	}

	private synchronized void checkNextRequest(int accountId) {
		Deque<LoginRequest> waiting = waitingRequests.get(accountId);
		if (waiting == null)
			return;
		LoginRequest next = waiting.poll();
		if (waiting.isEmpty())
			waitingRequests.remove(accountId);
		if (next == null)
			return;
		if (isUp()) {
			startCheck(next);
		} else {
			loginRequests.remove(next.connection());
			next.connection().close(new SM_L2AUTH_LOGIN_CHECK(false, null));
			checkNextRequest(accountId);
		}
	}

	/**
	 * This method is called by CM_ACCOUNT_AUTH_RESPONSE LoginServer packets to notify GameServer about results of client authentication.
	 */
	public void accountAuthenticationResponse(int accountId, String accountName, boolean result, long creationDate,
		AccountTime accountTime, byte accessLevel, byte membership, String allowedHddSerial) {
		AionConnection client = removeLoginRequest(accountId);
		try {
			authenticate(client, accountId, accountName, result, creationDate, accountTime, accessLevel, membership, allowedHddSerial);
		} finally {
			if (client != null)
				finishLoading(accountId, client);
		}
	}

	private void authenticate(AionConnection client, int accountId, String accountName, boolean result, long creationDate, AccountTime accountTime,
		byte accessLevel, byte membership, String allowedHddSerial) {
		if (!result || client == null || client.isClosing() || !validateMacAndHddSerial(client, allowedHddSerial)) {
			if (client != null)
				client.close(new SM_L2AUTH_LOGIN_CHECK(false, accountName)); // LS sends no accName when result is false
			// The login server has moved the account to this game server only if it accepted the session key. Telling it otherwise about an account it
			// didn't accept would log out whoever plays on that account right now.
			if (result)
				notifyAboutAccountDisconnection(accountId);
			return;
		}
		Account account = AccountService.getAccount(accountId, accountName, creationDate, accountTime, accessLevel, membership, allowedHddSerial);
		boolean lockHddSerial = SecurityConfig.HDD_SERIAL_LOCK_UNLOCKED_ACCOUNTS && account.getAllowedHddSerial().isEmpty()
			&& !client.getHddSerial().isEmpty();
		AionConnection previousClient;
		synchronized (this) {
			if (client.isClosing()) { // closed while the account was loaded from the database
				notifyAboutAccountDisconnection(accountId);
				return;
			}
			if (lockHddSerial)
				account.setAllowedHddSerial(client.getHddSerial());
			// before the client is published, since the readers of loggedInAccounts don't synchronize on this and use its account
			client.setAccount(account);
			client.setState(AionConnection.State.AUTHED);
			// a client of the same account that is still connected, e.g. at the character selection while the login server link was down
			previousClient = loggedInAccounts.put(accountId, client);
		}
		if (lockHddSerial)
			sendPacket(new SM_CHANGE_ALLOWED_HDD_SERIAL(account));
		kickOnlineCharacters(account);
		if (previousClient != null)
			previousClient.close(SM_SYSTEM_MESSAGE.STR_KICK_ANOTHER_USER_TRY_LOGIN());
		log.info("{} authed with MAC: {} and HDD serial: {}", account, client.getMacAddress(), client.getHddSerial());
		client.sendPacket(new SM_L2AUTH_LOGIN_CHECK(true, accountName));
		sendPacket(new SM_ACCOUNT_CONNECTION_INFO(account.getId(), System.currentTimeMillis(), client.getIP(), client.getMacAddress(), client.getHddSerial()));
		List<String> cvars = collectCVars(accessLevel);
		if (!cvars.isEmpty())
			client.sendPacket(SM_LAUNCHER_ARGS.cvars(cvars));
	}

	private List<String> collectCVars(byte accessLevel) {
		List<String> cvars = new ArrayList<>(CustomConfig.CLIENT_CVARS);
		// re-enable UI cooldowns in case the player logged out in no-CD mode, as the client remembers its disabled UI cooldown setting
		Byte disableUICooldownsPermission = CommandsConfig.ACCESS_LEVELS.get("remove_skill_delay_all");
		if (disableUICooldownsPermission != null && accessLevel >= disableUICooldownsPermission)
			cvars.add("g_ignoreUICoolTime=0");
		if (accessLevel >= AdminConfig.CONSOLE) {
			cvars.add("con_disable_console=0");
			cvars.add("con_auto_complete=1");
		}
		return cvars;
	}

	private synchronized AionConnection removeLoginRequest(int accountId) {
		LoginRequest loginRequest = checkedRequests.remove(accountId);
		if (loginRequest == null)
			return null;
		checkStartNanos.remove(accountId);
		loginRequests.remove(loginRequest.connection);
		loadingAccounts.put(accountId, loginRequest.connection);
		return loginRequest.connection;
	}

	/**
	 * Ends loading the account after its client was either added to loggedInAccounts or given up, so a kick in between finds it in one of the two.
	 */
	private synchronized void finishLoading(int accountId, AionConnection client) {
		loadingAccounts.remove(accountId, client);
		checkNextRequest(accountId);
	}

	private void notifyAboutAccountDisconnection(int accountId) {
		if (!loggedInAccounts.containsKey(accountId))
			sendPacket(new SM_ACCOUNT_DISCONNECTED(accountId));
	}

	private boolean validateMacAndHddSerial(AionConnection client, String allowedHddSerial) {
		if (!client.getMacAddress().matches("^([0-9A-F]{2}-){5}[0-9A-F]{2}$")) {
			log.warn("{} sent an invalid MAC address (modified client or hack): {}", client, client.getMacAddress());
			return false;
		} else if (client.getHddSerial().length() > MAX_HDD_SERIAL_LENGTH) {
			log.warn("{} sent an HDD serial of {} characters (modified client or hack): {}", client, client.getHddSerial().length(), client.getHddSerial());
			return false;
		} else if (BannedMacManager.getInstance().isBanned(client.getMacAddress())) {
			log.info("{} was kicked due to mac ban", client);
			return false;
		} else if (HDDBanService.getInstance().isBanned(client.getHddSerial())) {
			log.info("{} was kicked because hdd serial {} is banned", client, client.getHddSerial());
			return false;
		} else if (SecurityConfig.HDD_SERIAL_LOCK_ENABLE && !allowedHddSerial.isEmpty() && !allowedHddSerial.equals(client.getHddSerial())) {
			log.info("{} was kicked due to hdd serial mismatch. Expected {} but client connected with {}", client, allowedHddSerial, client.getHddSerial());
			return false;
		}
		return true;
	}

	private void kickOnlineCharacters(Account account) {
		for (PlayerAccountData accountData : account) {
			PlayerCommonData pcd = accountData.getPlayerCommonData();
			if (pcd.isOnline()) {
				Player player = World.getInstance().getPlayer(pcd.getPlayerObjId());
				if (player != null && player.getClientConnection() != null) {
					player.getClientConnection().close(SM_SYSTEM_MESSAGE.STR_KICK_ANOTHER_USER_TRY_LOGIN()); // kick
				}
			}
		}
	}

	/**
	 * Starts reconnection to LoginServer procedure. LoginServer in response will send reconnection key.
	 */
	public void requestAuthReconnection(int accountId, AionConnection client) {
		if (!client.equals(loggedInAccounts.get(accountId)) || !sendPacket(new SM_ACCOUNT_RECONNECT_KEY(client.getAccount().getId())))
			client.close(/* closePacket */);
	}

	/**
	 * This method is called by CM_ACCOUNT_RECONNECT_KEY LoginServer packets to give GameServer reconnection key for client that was requesting
	 * reconnection.
	 */
	public void authReconnectionResponse(int accountId, int reconnectKey) {
		AionConnection client = loggedInAccounts.get(accountId);
		if (client == null)
			return;
		client.close(new SM_RECONNECT_KEY(reconnectKey));
	}

	/**
	 * This method is called by CM_REQUEST_KICK_ACCOUNT LoginServer packets to request GameServer to disconnect client with given account id.
	 */
	public void kickAccount(int accountId, boolean notifyDoubleLogin) {
		AionConnection client;
		AionConnection loadingClient;
		synchronized (this) {
			client = loggedInAccounts.get(accountId);
			loadingClient = loadingAccounts.get(accountId); // gives up logging in when it sees the client closing
		}
		if (client != null) {
			log.info("Kicking account ID {} by LS request", accountId);
			client.close(notifyDoubleLogin ? SM_SYSTEM_MESSAGE.STR_KICK_ANOTHER_USER_TRY_LOGIN() : null);
		}
		if (loadingClient != null && loadingClient != client) {
			log.info("Kicking account ID {} while loading by LS request", accountId);
			loadingClient.close(notifyDoubleLogin ? SM_SYSTEM_MESSAGE.STR_KICK_ANOTHER_USER_TRY_LOGIN() : null);
		}
	}

	public void sendLoggedInAccounts() {
		sendPacket(new SM_ACCOUNT_LIST(new ArrayList<>(loggedInAccounts.values())));
	}

	public void sendLsControlPacket(int type, int param, Player player, Player admin) {
		sendPacket(new SM_LS_CONTROL(type, param, player, admin));
	}

	public AionConnection accountUpdate(int accountId, int type, byte param) {
		AionConnection client = loggedInAccounts.get(accountId);
		if (client != null) {
			Account account = client.getAccount();
			if (type == 1)
				account.setAccessLevel(param);
			else if (type == 2)
				account.setMembership(param);
			return client;
		}
		return null;
	}

	public void sendBanPacket(byte type, int accountId, String ip, int time, int adminObjId) {
		sendPacket(new SM_BAN(type, accountId, ip, time, adminObjId));
	}

	/**
	 * @return False if the login server isn't connected and authenticated, so the packet was not sent.
	 */
	public boolean sendPacket(LsServerPacket pk) {
		LoginServerConnection lsCon = this.lsCon;
		// A closing link drops the packet but stays authenticated until its last packet ran, which can take a while. A client waiting for the answer
		// would wait forever.
		if (lsCon == null || lsCon.getState() != State.AUTHED || lsCon.isClosing())
			return false;
		lsCon.sendPacket(pk);
		return true;
	}

	private static class SingletonHolder {

		protected static final LoginServer instance = new LoginServer();
	}

	private record LoginRequest(int accountId, AionConnection connection, SM_ACCOUNT_AUTH lsAuthRequest) {}
}
