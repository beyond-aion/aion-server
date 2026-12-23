package com.aionemu.loginserver.network.gameserver;

import java.util.concurrent.*;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.commons.network.netty.NettyConnection;
import com.aionemu.commons.network.packet.BaseClientPacket;
import com.aionemu.loginserver.GameServerInfo;
import com.aionemu.loginserver.PingPongTask;
import com.aionemu.loginserver.controller.AccountController;
import com.aionemu.loginserver.network.factories.GsPacketHandlerFactory;

import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;

/**
 * Object representing connection between LoginServer and GameServer.
 * 
 * @author -Nemesiss-
 */
public class GsConnection extends NettyConnection<GsServerPacket, GsConnection.State> {

	private static final Logger log = LoggerFactory.getLogger(GsConnection.class);
	/**
	 * Packets of game servers are executed concurrently, not one after another.
	 */
	private static final ExecutorService PACKET_EXECUTOR = Executors.newCachedThreadPool();
	private static final ScheduledExecutorService PINGPONG_EXECUTOR = Executors.newSingleThreadScheduledExecutor();

	static {
		((ThreadPoolExecutor) PACKET_EXECUTOR).setCorePoolSize(1);
	}

	public enum State {
		CONNECTED,
		AUTHED
	}

	private volatile GameServerInfo gameServerInfo = null;

	private final PingPongTask pingPongTask = new PingPongTask(this);

	public GsConnection(Channel channel) {
		super(channel, PACKET_EXECUTOR, State.CONNECTED);
	}

	@Override
	protected BaseClientPacket<?> createPacket(ByteBuf data) {
		return GsPacketHandlerFactory.handle(data, this);
	}

	@Override
	protected int getMaxPendingPackets() {
		return 10_000;
	}

	/**
	 * A packet that hangs must not keep the ID of the game server taken, so it could not register again.
	 */
	@Override
	protected long getDisconnectTimeoutMillis() {
		return 30_000;
	}

	@Override
	protected final void onDisconnect() {
		pingPongTask.stop();
		log.info("{} disconnected", this);
		// under the lock that accounts are added with, so that a packet of this connection that is still running can't add one after the clearing
		synchronized (AccountController.class) {
			GameServerInfo gameServerInfo = this.gameServerInfo;
			if (gameServerInfo != null) {
				gameServerInfo.clearAccountsOnGameServer(); // before the server can register again
				gameServerInfo.setConnection(null);
				this.gameServerInfo = null;
			}
		}
		AccountController.updateServerListForAllLoggedInPlayers();
	}

	/**
	 * Stops the executors of all game server connections. Call after their channels were closed.
	 */
	public static void shutdownExecutors() {
		PINGPONG_EXECUTOR.shutdown();
		PACKET_EXECUTOR.shutdown();
		try {
			PINGPONG_EXECUTOR.awaitTermination(1, TimeUnit.SECONDS);
			PACKET_EXECUTOR.awaitTermination(1, TimeUnit.SECONDS);
		} catch (InterruptedException _) {
		}
	}

	@Override
	public void setState(State state) {
		super.setState(state);
		if (state == State.AUTHED)
			pingPongTask.start(PINGPONG_EXECUTOR);
	}

	/**
	 * @return GameServerInfo for this GsConnection or null if this GsConnection is not authenticated yet.
	 */
	public GameServerInfo getGameServerInfo() {
		return gameServerInfo;
	}

	public void setGameServerInfo(GameServerInfo gameServerInfo) {
		this.gameServerInfo = gameServerInfo;
	}

	public PingPongTask getPingPongTask() {
		return pingPongTask;
	}

	@Override
	public String toString() {
		StringBuilder sb = new StringBuilder("Game server");
		GameServerInfo gameServerInfo = this.gameServerInfo;
		if (gameServerInfo != null)
			sb.append(" #").append(gameServerInfo.getId());
		sb.append(" ").append(getIP());
		return sb.toString();
	}

	@Override
	protected boolean isAuthenticated() {
		return getState() == State.AUTHED;
	}

	@Override
	protected long getAuthTimeoutMillis() {
		return 30_000;
	}

	@Override
	protected void onConnect() {
		log.info("Game server connected: {}", getIP());
	}
}
