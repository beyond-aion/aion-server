package com.aionemu.gameserver.network.loginserver;

import com.aionemu.commons.network.packet.ClientPacketFactory;
import com.aionemu.gameserver.network.loginserver.LoginServerConnection.State;
import com.aionemu.gameserver.network.loginserver.clientpackets.*;

import io.netty.buffer.ByteBuf;

/**
 * @author Neon
 */
public class LsClientPacketFactory extends ClientPacketFactory<LoginServerConnection, LsClientPacket> {

	private static final LsClientPacketFactory INSTANCE = new LsClientPacketFactory();

	private LsClientPacketFactory() {
		register(0, CM_GS_AUTH_RESPONSE.class, State.CONNECTED);
		register(1, CM_ACCOUNT_AUTH_RESPONSE.class, State.AUTHED);
		register(2, CM_REQUEST_KICK_ACCOUNT.class, State.AUTHED);
		register(3, CM_ACCOUNT_RECONNECT_KEY.class, State.AUTHED);
		register(4, CM_LS_CONTROL_RESPONSE.class, State.AUTHED);
		register(5, CM_BAN_RESPONSE.class, State.AUTHED);
		register(8, CM_GS_CHARACTER_RESPONSE.class, State.AUTHED);
		register(9, CM_MACBAN_LIST.class, State.AUTHED);
		register(10, CM_HDD_BANLIST.class, State.AUTHED);
		register(11, CM_LS_PING.class, State.AUTHED);
		register(12, CM_PTRANSFER_RESPONSE.class, State.AUTHED);
	}

	public static LsClientPacket tryCreatePacket(ByteBuf data, LoginServerConnection client) {
		return INSTANCE.createPacket(data, client);
	}
}
