package com.aionemu.gameserver.questEngine.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class TemporaryQuestProgressTest {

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
