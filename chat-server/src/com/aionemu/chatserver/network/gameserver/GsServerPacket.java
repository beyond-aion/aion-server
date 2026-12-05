package com.aionemu.chatserver.network.gameserver;

import com.aionemu.chatserver.network.gameserver.serverpackets.SM_GS_AUTH_RESPONSE;
import com.aionemu.chatserver.network.gameserver.serverpackets.SM_PLAYER_AUTH_RESPONSE;
import com.aionemu.commons.network.packet.BaseServerPacket;

/**
 * Base class for every CS -> GameServer Server Packet.
 * 
 * @author -Nemesiss-
 */
public abstract class GsServerPacket extends BaseServerPacket<GsConnection> {

	static {
		register(0, SM_GS_AUTH_RESPONSE.class);
		register(1, SM_PLAYER_AUTH_RESPONSE.class);
	}
}
