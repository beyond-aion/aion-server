package com.aionemu.gameserver.network.chatserver;

import com.aionemu.commons.network.packet.ClientPacketFactory;
import com.aionemu.gameserver.network.chatserver.ChatServerConnection.State;
import com.aionemu.gameserver.network.chatserver.clientpackets.CM_CS_AUTH_RESPONSE;
import com.aionemu.gameserver.network.chatserver.clientpackets.CM_CS_PLAYER_AUTH_RESPONSE;

import io.netty.buffer.ByteBuf;

/**
 * @author Neon
 */
public class CsClientPacketFactory extends ClientPacketFactory<ChatServerConnection, CsClientPacket> {

	private static final CsClientPacketFactory INSTANCE = new CsClientPacketFactory();

	private CsClientPacketFactory() {
		register(0, CM_CS_AUTH_RESPONSE.class, State.CONNECTED);
		register(1, CM_CS_PLAYER_AUTH_RESPONSE.class, State.AUTHED);
	}

	public static CsClientPacket tryCreatePacket(ByteBuf data, ChatServerConnection client) {
		return INSTANCE.createPacket(data, client);
	}
}
