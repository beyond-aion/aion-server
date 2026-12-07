package com.aionemu.loginserver.network.factories;

import com.aionemu.commons.network.packet.ClientPacketFactory;
import com.aionemu.loginserver.network.gameserver.GsClientPacket;
import com.aionemu.loginserver.network.gameserver.GsConnection;
import com.aionemu.loginserver.network.gameserver.GsConnection.State;
import com.aionemu.loginserver.network.gameserver.clientpackets.*;

import io.netty.buffer.ByteBuf;

/**
 * @author -Nemesiss-
 */
public class GsPacketHandlerFactory extends ClientPacketFactory<GsConnection, GsClientPacket> {

	private static final GsPacketHandlerFactory INSTANCE = new GsPacketHandlerFactory();

	private GsPacketHandlerFactory() {
		register(0, CM_GS_AUTH.class, State.CONNECTED);
		register(1, CM_ACCOUNT_AUTH.class, State.AUTHED);
		register(2, CM_ACCOUNT_RECONNECT_KEY.class, State.AUTHED);
		register(3, CM_ACCOUNT_DISCONNECTED.class, State.AUTHED);
		register(4, CM_ACCOUNT_LIST.class, State.AUTHED);
		register(5, CM_LS_CONTROL.class, State.AUTHED);
		register(6, CM_BAN.class, State.AUTHED);
		register(7, CM_ACCOUNT_CONNECTION_INFO.class, State.AUTHED);
		register(8, CM_GS_CHARACTER.class, State.AUTHED);
		register(9, CM_MACBAN_CONTROL.class, State.AUTHED);
		register(10, CM_HDDBAN_CONTROL.class, State.AUTHED);
		register(11, CM_CHANGE_ALLOWED_HDD_SERIAL.class, State.AUTHED);
		register(12, CM_GS_PONG.class, State.AUTHED);
		register(13, CM_PTRANSFER_CONTROL.class, State.AUTHED);
	}

	public static GsClientPacket handle(ByteBuf data, GsConnection client) {
		return INSTANCE.createPacket(data, client);
	}
}
