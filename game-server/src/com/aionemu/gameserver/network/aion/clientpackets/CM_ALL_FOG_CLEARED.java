package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.network.aion.AionClientPacket;

public class CM_ALL_FOG_CLEARED extends AionClientPacket {

	@Override
	protected void readImpl() {
		// The client always sends 1 once the whole map has been revealed.
		readC();
	}

	@Override
	protected void runImpl() {
		// Retail only stores the all-fog-cleared flag; nothing consumes it.
	}
}
