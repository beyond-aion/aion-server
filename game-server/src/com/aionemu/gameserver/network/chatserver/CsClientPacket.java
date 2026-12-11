package com.aionemu.gameserver.network.chatserver;

import com.aionemu.commons.network.packet.BaseClientPacket;

/**
 * @author ATracer
 */
public abstract class CsClientPacket extends BaseClientPacket<ChatServerConnection> {

	protected void sendPacket(CsServerPacket msg) {
		getConnection().sendPacket(msg);
	}
}
