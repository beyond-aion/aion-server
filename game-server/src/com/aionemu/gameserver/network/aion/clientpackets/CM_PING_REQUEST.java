package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_PING_RESPONSE;

/**
 * This packet is sent when player write /ping
 * 
 * @author dragoon112
 */
public class CM_PING_REQUEST extends AionClientPacket {

	@Override
	protected void readImpl() {
		// empty
	}

	@Override
	protected void runImpl() {
		sendPacket(new SM_PING_RESPONSE());
	}
}
