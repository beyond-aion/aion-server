package com.aionemu.chatserver.network.gameserver;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.chatserver.network.factories.GsPacketHandlerFactory;
import com.aionemu.chatserver.service.GameServerService;
import com.aionemu.commons.network.netty.NettyConnection;
import com.aionemu.commons.network.packet.BaseClientPacket;

import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.util.concurrent.EventExecutor;

/**
 * @author KID
 */
public class GsConnection extends NettyConnection<GsServerPacket, GsConnection.State> {

	private static final Logger log = LoggerFactory.getLogger(GsConnection.class);

	public enum State {
		CONNECTED,
		AUTHED
	}

	public GsConnection(Channel channel, EventExecutor packetExecutor) {
		super(channel, packetExecutor, State.CONNECTED);
	}

	@Override
	protected BaseClientPacket<?> createPacket(ByteBuf data) {
		return GsPacketHandlerFactory.handle(data, this);
	}

	@Override
	protected int getMaxPendingPackets() {
		return 10_000;
	}

	@Override
	protected void onConnect() {
		log.info("Game server connected: {}", getIP());
	}

	/**
	 * A packet that hangs must not keep the game server registered, so it could not register again.
	 */
	@Override
	protected long getDisconnectTimeoutMillis() {
		return 30_000;
	}

	@Override
	protected void onDisconnect() {
		if (isAuthenticated())
			GameServerService.getInstance().setOffline(this);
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
	public String toString() {
		return "Game server " + getIP();
	}
}
