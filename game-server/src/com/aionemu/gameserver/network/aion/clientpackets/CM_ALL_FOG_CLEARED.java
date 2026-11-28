package com.aionemu.gameserver.network.aion.clientpackets;

import java.util.Set;

import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.network.aion.AionConnection.State;


public class CM_ALL_FOG_CLEARED extends AionClientPacket {

	public CM_ALL_FOG_CLEARED(int opcode, Set<State> validStates) {
		super(opcode, validStates);
	}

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
