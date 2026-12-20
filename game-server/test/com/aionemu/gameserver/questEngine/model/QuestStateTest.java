package com.aionemu.gameserver.questEngine.model;

import static org.junit.jupiter.api.Assertions.*;

import java.io.StringReader;
import java.sql.Timestamp;

import org.junit.jupiter.api.Test;

import jakarta.xml.bind.JAXB;

import com.aionemu.gameserver.dataholders.QuestsData;
import com.aionemu.gameserver.model.gameobjects.Persistable;
import com.aionemu.gameserver.model.gameobjects.Persistable.PersistentState;
import com.aionemu.gameserver.model.templates.QuestTemplate;

class QuestStateTest {

	private static final QuestTemplate WEEKLY = JAXB.unmarshal(new StringReader("""
		<quests><quest id="18971" repeat_cycle="WED" max_repeat_count="255"/></quests>
		"""), QuestsData.class).getQuestById(18971);

	@Test
	void changingOnlyTheStepMarksALoadedQuestForSaving() {
		QuestState quest = new QuestState(25082, QuestStatus.START);
		quest.setPersistentState(PersistentState.UPDATED);
		quest.setQuestVarById(0, 1);
		assertTrue(Persistable.CHANGED.test(quest));
		assertEquals(1, quest.getQuestVars().getQuestVars());
	}

	@Test
	void onlyAcceptedQuestsAndPendingRewardsAreActive() {
		assertFalse(new QuestState(1, QuestStatus.LOCKED).isActive());
		assertTrue(new QuestState(1, QuestStatus.START).isActive());
		assertTrue(new QuestState(1, QuestStatus.REWARD).isActive());
		assertFalse(new QuestState(1, QuestStatus.COMPLETE).isActive());
	}

	@Test
	void resetsOnlyOnceUntilTheQuestIsCompletedAgain() {
		QuestState quest = new QuestState(18971, QuestStatus.COMPLETE);
		quest.setNextRepeatTime(new Timestamp(1));
		quest.setPersistentState(PersistentState.UPDATED);
		assertTrue(quest.resetRepeatPeriod(WEEKLY));
		assertEquals(0, quest.getCompletionsSinceReset());
		assertTrue(Persistable.CHANGED.test(quest));

		quest.setPersistentState(PersistentState.UPDATED);
		assertFalse(quest.resetRepeatPeriod(WEEKLY));
		assertFalse(Persistable.CHANGED.test(quest));

		quest.setStatus(QuestStatus.START);
		quest.setStatus(QuestStatus.COMPLETE);
		quest.setNextRepeatTime(new Timestamp(Long.MAX_VALUE));
		assertFalse(quest.resetRepeatPeriod(WEEKLY));
		assertEquals(1, quest.getCompletionsSinceReset());
		quest.setNextRepeatTime(new Timestamp(1));
		assertTrue(quest.resetRepeatPeriod(WEEKLY));
		assertEquals(2, quest.getCompleteCountAtReset());
	}

	@Test
	void keepsHistoryForRemovedTemplatesAndQuestsWithoutARepeatTime() {
		QuestState quest = new QuestState(18971, QuestStatus.COMPLETE);
		assertFalse(quest.resetRepeatPeriod(null));
		assertFalse(quest.resetRepeatPeriod(new QuestTemplate()));
		assertEquals(1, quest.getCompletionsSinceReset());
	}
}
