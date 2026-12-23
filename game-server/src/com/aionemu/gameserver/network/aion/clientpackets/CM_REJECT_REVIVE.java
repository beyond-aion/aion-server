package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.network.aion.AionClientPacket;

/**
 * This packet is sent when a player declines to get revived by another player.
 * 
 * @author Neon
 */
public class CM_REJECT_REVIVE extends AionClientPacket {

	@Override
	protected void readImpl() {
	}

	@Override
	protected void runImpl() {
		getConnection().getActivePlayer().setPlayerResActivate(false);
	}
}
