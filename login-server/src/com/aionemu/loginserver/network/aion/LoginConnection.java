package com.aionemu.loginserver.network.aion;

import java.security.interfaces.RSAPrivateKey;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import javax.crypto.SecretKey;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.commons.network.netty.NettyConnection;
import com.aionemu.commons.network.netty.NettyPipeline;
import com.aionemu.commons.network.packet.BaseClientPacket;
import com.aionemu.loginserver.configs.Config;
import com.aionemu.loginserver.controller.AccountController;
import com.aionemu.loginserver.controller.AccountTimeController;
import com.aionemu.loginserver.model.Account;
import com.aionemu.loginserver.network.aion.serverpackets.SM_INIT;
import com.aionemu.loginserver.network.factories.AionPacketHandlerFactory;
import com.aionemu.loginserver.network.ncrypt.CryptEngine;
import com.aionemu.loginserver.network.ncrypt.EncryptedRSAKeyPair;
import com.aionemu.loginserver.network.ncrypt.KeyGen;

import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.util.concurrent.GlobalEventExecutor;

/**
 * Object representing connection between LoginServer and Aion Client.
 * 
 * @author -Nemesiss-
 */
public class LoginConnection extends NettyConnection<AionServerPacket, LoginConnection.State> {

	private static final Logger log = LoggerFactory.getLogger(LoginConnection.class);

	private static final int MAX_PACKET_SIZE = 8192 * 2;
	/**
	 * The checksum and the padding to whole Blowfish blocks that the encryption appends at most.
	 */
	private static final int MAX_ENCRYPTION_OVERHEAD = 16;
	/**
	 * Time a client that chose a game server has to log in there after leaving the login server. Afterwards its session key is no longer accepted.
	 */
	static volatile long joinTimeoutMillis = 60_000;
	private volatile ScheduledFuture<?> joinTimeout;

	private int sessionId = hashCode();

	/**
	 * Account object for this connection. If state = AUTHED_LOGIN, account can't be null.
	 */
	private volatile Account account;

	/**
	 * Crypt to encrypt/decrypt packets. Only used by the I/O thread of the channel.
	 */
	private final CryptEngine cryptEngine = new CryptEngine();

	private volatile boolean joinedGs; // set by a packet of the game server, read when this connection closes
	private EncryptedRSAKeyPair encryptedRSAKeyPair;
	private volatile SessionKey sessionKey;

	public enum State {
		/**
		 * Means that client just connects
		 */
		CONNECTED,

		/**
		 * Means that clients GameGuard is authenticated
		 */
		AUTHED_GG,

		/**
		 * Means that client is logged in.
		 */
		AUTHED_LOGIN
	}

	public LoginConnection(Channel channel, Executor packetExecutor) {
		super(channel, packetExecutor, State.CONNECTED);
	}

	/**
	 * Sets up the channel of an Aion game client.
	 */
	public static void initChannel(Channel channel, Executor packetExecutor) {
		LoginConnection connection = new LoginConnection(channel, packetExecutor);
		// the encryption appends to the packet after its size was checked
		NettyPipeline.init(channel, connection, MAX_PACKET_SIZE, MAX_PACKET_SIZE - MAX_ENCRYPTION_OVERHEAD,
			new LoginCryptHandler(connection, connection.cryptEngine));
	}

	@Override
	protected final void encrypt(ByteBuf buffer, int start) {
		buffer.ensureWritable(MAX_ENCRYPTION_OVERHEAD);
		int size = cryptEngine.encrypt(buffer, start + 2, buffer.writerIndex() - start - 2) + 2;
		buffer.writerIndex(start + size);
		buffer.setShortLE(start, size);
	}

	/**
	 * Creates the packet from the decrypted data, which the crypt handler has already verified.
	 */
	@Override
	protected BaseClientPacket<?> createPacket(ByteBuf data) {
		BaseClientPacket<?> packet = AionPacketHandlerFactory.handle(data, this);
		if (packet == null && getState() != State.AUTHED_LOGIN) // the client sends nothing else before the login, so it's not a client
			getChannel().close();
		return packet;
	}

	@Override
	protected final void onDisconnect() {
		Account account = this.account;
		if (account == null)
			return;
		if (!joinedGs) {
			AccountController.removeAccountOnLS(this);
			AccountTimeController.updateOnLogout(account);
		} else if (AccountController.isRegisteredOnLS(this)) {
			// The account stays registered for the game server, which asks for its session key when the client arrives there and takes the account
			// over. A client that never arrives (it crashed, or the game server did) would otherwise stay registered with a valid session key
			// until someone logs in with the account again.
			long timeoutMillis = joinTimeoutMillis;
			joinTimeout = GlobalEventExecutor.INSTANCE.schedule(() -> {
				if (AccountController.removeAccountOnLS(this))
					log.info("{} chose a game server but didn't log in there within {} seconds", this, timeoutMillis / 1000);
			}, timeoutMillis, TimeUnit.MILLISECONDS);
			if (!AccountController.isRegisteredOnLS(this)) // the game server took the account over just now, before the timer was set
				cancelJoinTimeout();
		}
	}

	@Override
	protected boolean isAuthenticated() {
		return getState() == State.AUTHED_LOGIN;
	}

	@Override
	protected long getAuthTimeoutMillis() {
		return Config.CLIENT_AUTH_TIMEOUT_SECONDS * 1000L;
	}

	@Override
	protected int getMaxPendingPackets() {
		return 50;
	}

	@Override
	protected long getMaxPendingWriteBytes() {
		return 256 * 1024;
	}

	@Override
	protected long getMaxSendStallMillis() {
		return 60_000;
	}

	/**
	 * Called when a game server has taken the account over. The pending timer would keep this connection in memory until it runs.
	 */
	public void cancelJoinTimeout() {
		ScheduledFuture<?> joinTimeout = this.joinTimeout;
		if (joinTimeout != null)
			joinTimeout.cancel(false);
	}

	public final byte[] getEncryptedModulus() {
		return encryptedRSAKeyPair.getEncryptedModulus();
	}

	public final RSAPrivateKey getRSAPrivateKey() {
		return (RSAPrivateKey) encryptedRSAKeyPair.getRSAKeyPair().getPrivate();
	}

	public final int getSessionId() {
		return sessionId;
	}

	/**
	 * @return Account object that this client logged in, or null
	 */
	public final Account getAccount() {
		return account;
	}

	public final void setAccount(Account account) {
		this.account = account;
	}

	public final SessionKey getSessionKey() {
		return sessionKey;
	}

	public final void setSessionKey(SessionKey sessionKey) {
		this.sessionKey = sessionKey;
	}

	public boolean isJoinedGs() {
		return joinedGs;
	}

	public final void setJoinedGs() {
		joinedGs = true;
	}

	@Override
	public String toString() {
		Account account = this.account;
		return (account == null ? "Client " : account + " ") + getIP();
	}

	@Override
	protected void onConnect() {
		log.info("Connection attempt from: {}", getIP());
		encryptedRSAKeyPair = KeyGen.getEncryptedRSAKeyPair();
		SecretKey blowfishKey = KeyGen.generateBlowfishKey();

		cryptEngine.updateKey(blowfishKey.getEncoded());

		sendPacket(new SM_INIT(this, blowfishKey));
	}
}
