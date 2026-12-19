package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.services.QuestService;

/**
 * @author ginho1, Neon
 */
public class CM_QUEST_SHARE extends AionClientPacket {

	private int questId;

	@Override
	protected void readImpl() {
		this.questId = readD();
	}

	@Override
	protected void runImpl() {
		QuestService.shareQuest(getConnection().getActivePlayer(), questId);
	}
}
