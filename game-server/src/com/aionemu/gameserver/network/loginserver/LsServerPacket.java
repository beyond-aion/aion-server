package com.aionemu.gameserver.network.loginserver;

import com.aionemu.commons.network.packet.BaseServerPacket;
import com.aionemu.gameserver.network.loginserver.serverpackets.*;

/**
 * Base class for every GameServer -> Login Server Packet.
 * 
 * @author -Nemesiss-
 */
public abstract class LsServerPacket extends BaseServerPacket<LoginServerConnection> {

	static {
		register(0, SM_GS_AUTH.class);
		register(1, SM_ACCOUNT_AUTH.class);
		register(2, SM_ACCOUNT_RECONNECT_KEY.class);
		register(3, SM_ACCOUNT_DISCONNECTED.class);
		register(4, SM_ACCOUNT_LIST.class);
		register(5, SM_LS_CONTROL.class);
		register(6, SM_BAN.class);
		register(7, SM_ACCOUNT_CONNECTION_INFO.class);
		register(8, SM_GS_CHARACTER.class);
		register(9, SM_MACBAN_CONTROL.class);
		register(10, SM_HDDBAN_CONTROL.class);
		register(11, SM_CHANGE_ALLOWED_HDD_SERIAL.class);
		register(12, SM_LS_PONG.class);
		register(13, SM_PTRANSFER_CONTROL.class);
	}
}
