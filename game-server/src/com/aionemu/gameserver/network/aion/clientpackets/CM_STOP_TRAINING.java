package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionClientPacket;

/**
 * @author xTz
 */
public class CM_STOP_TRAINING extends AionClientPacket {

	@Override
	protected void readImpl() {
		// nothing to read
	}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();
		player.getPosition().getWorldMapInstance().getInstanceHandler().onStopTraining(player);
	}
}
