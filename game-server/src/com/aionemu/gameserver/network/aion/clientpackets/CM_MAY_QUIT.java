package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionClientPacket;

/**
 * The client sends this packet when starting the 10-second countdown before quitting the game.
 * 
 * @author xavier
 */
public class CM_MAY_QUIT extends AionClientPacket {

	@Override
	protected void readImpl() {
	}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();
		if (player != null)
			player.setQuitCountdownStartMillis(System.currentTimeMillis());
	}

}
