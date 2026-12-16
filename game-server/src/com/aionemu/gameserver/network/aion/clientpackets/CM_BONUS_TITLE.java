package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionClientPacket;

/**
 * @author -Enomine-
 */
public class CM_BONUS_TITLE extends AionClientPacket {

	private int bonusTitleId;

	@Override
	protected void readImpl() {
		bonusTitleId = readUH();
	}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();
		if (bonusTitleId != 0xFFFF)
			if (!player.getTitleList().contains(bonusTitleId))
				return;

		player.getTitleList().setBonusTitle(bonusTitleId);
	}
}
