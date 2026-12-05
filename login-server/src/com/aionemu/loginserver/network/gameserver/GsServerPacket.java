package com.aionemu.loginserver.network.gameserver;

import com.aionemu.commons.network.packet.BaseServerPacket;
import com.aionemu.loginserver.network.gameserver.serverpackets.*;

/**
 * Base class for every LS -> GameServer Server Packet.
 * 
 * @author -Nemesiss-
 */
public abstract class GsServerPacket extends BaseServerPacket<GsConnection> {

	static {
		register(0, SM_GS_AUTH_RESPONSE.class);
		register(1, SM_ACCOUNT_AUTH_RESPONSE.class);
		register(2, SM_REQUEST_KICK_ACCOUNT.class);
		register(3, SM_ACCOUNT_RECONNECT_KEY.class);
		register(4, SM_LS_CONTROL_RESPONSE.class);
		register(5, SM_BAN_RESPONSE.class);
		register(8, SM_GS_CHARACTER_RESPONSE.class);
		register(9, SM_MACBAN_LIST.class);
		register(10, SM_HDDBAN_LIST.class);
		register(11, SM_PING.class);
		register(12, SM_PTRANSFER_RESPONSE.class);
	}
}
