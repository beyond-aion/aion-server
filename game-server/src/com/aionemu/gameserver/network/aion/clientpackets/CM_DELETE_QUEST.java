package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.gameobjects.player.CustomPlayerState;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.templates.QuestTemplate;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.services.QuestService;

public class CM_DELETE_QUEST extends AionClientPacket {

	private int questId;

	@Override
	protected void readImpl() {
		questId = readD();
	}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();
		// ignored while a cutscene plays, the player flies a route or is between maps
		if (player.isInCustomState(CustomPlayerState.WATCHING_CUTSCENE) || player.isUsingFlightTransporterOrWindstream() || !player.isSpawned())
			return;
		QuestTemplate qt = DataManager.QUEST_DATA.getQuestById(questId);
		if (qt == null || qt.isCannotGiveup())
			return;

		if (qt.isTimer())
			QuestService.questTimerEnd(new QuestEnv(null, player, questId)); // only ends it if it belongs to this quest
		QuestService.abandonQuest(player, questId);
	}
}
