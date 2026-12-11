package com.aionemu.gameserver.network.loginserver;

import com.aionemu.commons.network.packet.BaseClientPacket;

/**
 * @author -Nemesiss-
 */
public abstract class LsClientPacket extends BaseClientPacket<LoginServerConnection> {

	protected void sendPacket(LsServerPacket msg) {
		getConnection().sendPacket(msg);
	}
}
