package com.aionemu.gameserver.questEngine.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class TemporaryQuestProgressTest {

	@Test
	void steelRakeOnlyPersistsTheScrollExit() {
		for (int questId : new int[] { 3200, 4200 }) {
			var qs = new QuestState(questId, QuestStatus.START);
			qs.setTemporaryQuestVar(1);
			qs.setTemporaryQuestVar(2);
			assertEquals(2, qs.getQuestVars().getQuestVars());
			assertEquals(0, qs.getPersistentQuestVar());
			qs.setQuestVar(3);
			assertEquals(3, qs.getPersistentQuestVar());
		}
	}

	@Test
	void arenaRetriesKeepThePreviousCheckpointUntilTheTenthKill() {
		for (int questId : new int[] { 1922, 2947 }) {
			for (int checkpoint : new int[] { 4, 6, 0x0A000006 }) {
				var qs = new QuestState(questId, QuestStatus.START);
				qs.setQuestVar(checkpoint);
				qs.setTemporaryQuestVar(5);
				assertEquals(0, qs.getQuestVarById(4));
				for (int kills = 1; kills < 10; kills++) {
					qs.setTemporaryQuestVarById(4, kills);
					assertEquals(kills, qs.getQuestVarById(4));
					assertEquals(checkpoint, qs.getPersistentQuestVar());
				}
				qs.setQuestVarById(4, 10);
				assertEquals(0x0A000005, qs.getPersistentQuestVar());
			}
		}
	}

	@Test
	void temporaryStepsKeepTheEntryCheckpointThroughUnrelatedSaves() {
		var qs = new QuestState(1099, QuestStatus.START);
		qs.setQuestVar(1);
		qs.setTemporaryQuestVar(99);
		qs.setTemporaryQuestVar(2);
		qs.setTemporaryQuestVar(54);
		qs.setBranch(2);
		assertEquals(54, qs.getQuestVars().getQuestVars());
		assertEquals(1, qs.getPersistentQuestVar());
		qs.setStatus(QuestStatus.REWARD);
		assertEquals(54, qs.getPersistentQuestVar());
	}

	@Test
	void ordinaryUpdatesReplaceTheCheckpoint() {
		var qs = new QuestState(24030, QuestStatus.START);
		qs.setQuestVar(5);
		qs.setTemporaryQuestVar(6);
		qs.setQuestVarById(1, 1);
		assertEquals(70, qs.getPersistentQuestVar());
		qs.setTemporaryQuestVar(7);
		qs.setQuestVar(5);
		assertEquals(5, qs.getPersistentQuestVar());
	}
}
