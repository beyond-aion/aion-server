package com.aionemu.gameserver.network.chatserver;

import com.aionemu.commons.network.packet.BaseServerPacket;
import com.aionemu.gameserver.network.chatserver.serverpackets.SM_CS_AUTH;
import com.aionemu.gameserver.network.chatserver.serverpackets.SM_CS_PLAYER_AUTH;
import com.aionemu.gameserver.network.chatserver.serverpackets.SM_CS_PLAYER_GAG;
import com.aionemu.gameserver.network.chatserver.serverpackets.SM_CS_PLAYER_LOGOUT;

/**
 * @author ATracer
 */
public abstract class CsServerPacket extends BaseServerPacket<ChatServerConnection> {

	static {
		register(0, SM_CS_AUTH.class);
		register(1, SM_CS_PLAYER_AUTH.class);
		register(2, SM_CS_PLAYER_LOGOUT.class);
		register(3, SM_CS_PLAYER_GAG.class);
	}
}
