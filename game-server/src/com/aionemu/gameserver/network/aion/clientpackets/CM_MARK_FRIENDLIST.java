package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_MARK_FRIENDLIST;

/**
 * @author xTz, Rolandas
 */
public class CM_MARK_FRIENDLIST extends AionClientPacket {

	@Override
	protected void readImpl() {
		// nothing to read
	}

	@Override
	protected void runImpl() {
		sendPacket(new SM_MARK_FRIENDLIST());
	}
}
