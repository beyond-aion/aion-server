package com.aionemu.chatserver.network.factories;

import com.aionemu.chatserver.network.gameserver.GsClientPacket;
import com.aionemu.chatserver.network.gameserver.GsConnection;
import com.aionemu.chatserver.network.gameserver.GsConnection.State;
import com.aionemu.chatserver.network.gameserver.clientpackets.CM_CS_AUTH;
import com.aionemu.chatserver.network.gameserver.clientpackets.CM_PLAYER_AUTH;
import com.aionemu.chatserver.network.gameserver.clientpackets.CM_PLAYER_GAG;
import com.aionemu.chatserver.network.gameserver.clientpackets.CM_PLAYER_LOGOUT;
import com.aionemu.commons.network.packet.ClientPacketFactory;

import io.netty.buffer.ByteBuf;

/**
 * @author -Nemesiss-
 */
public class GsPacketHandlerFactory extends ClientPacketFactory<GsConnection, GsClientPacket> {

	private static final GsPacketHandlerFactory INSTANCE = new GsPacketHandlerFactory();

	private GsPacketHandlerFactory() {
		register(0, CM_CS_AUTH.class, State.CONNECTED);
		register(1, CM_PLAYER_AUTH.class, State.AUTHED);
		register(2, CM_PLAYER_LOGOUT.class, State.AUTHED);
		register(3, CM_PLAYER_GAG.class, State.AUTHED);
	}

	public static GsClientPacket handle(ByteBuf data, GsConnection client) {
		return INSTANCE.createPacket(data, client);
	}
}
