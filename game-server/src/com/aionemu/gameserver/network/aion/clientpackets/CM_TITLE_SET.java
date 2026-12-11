package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionClientPacket;

/**
 * @author Nemiroff, cura
 */
public class CM_TITLE_SET extends AionClientPacket {

	private int titleId;

	@Override
	protected void readImpl() {
		titleId = readUH();
	}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();
		if (titleId != 0xFFFF)
			if (!player.getTitleList().contains(titleId))
				return;

		player.getTitleList().setDisplayTitle(titleId);
	}
}
