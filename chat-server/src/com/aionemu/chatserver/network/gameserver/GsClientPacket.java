package com.aionemu.chatserver.network.gameserver;

import com.aionemu.commons.network.packet.BaseClientPacket;

/**
 * @author KID
 */
public abstract class GsClientPacket extends BaseClientPacket<GsConnection> {

	protected void sendPacket(GsServerPacket msg) {
		getConnection().sendPacket(msg);
	}
}
