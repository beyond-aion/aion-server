package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_BLINK;

/**
 * Client confirms that it moved itself to the position of the last {@link SM_BLINK}. The server already has the player there, so the confirmation
 * only ends the wait for it.
 */
public class CM_BLINK extends AionClientPacket {

	@Override
	protected void readImpl() {
	}

	@Override
	protected void runImpl() {
		getConnection().getActivePlayer().getFlyController().onBlinkConfirmed();
	}
}
