package com.aionemu.loginserver.network.gameserver;

import com.aionemu.commons.network.packet.BaseClientPacket;

/**
 * Base class for every GameServer -> LS Client Packet
 * 
 * @author -Nemesiss-
 */
public abstract class GsClientPacket extends BaseClientPacket<GsConnection> {

	protected void sendPacket(GsServerPacket msg) {
		getConnection().sendPacket(msg);
	}
}
