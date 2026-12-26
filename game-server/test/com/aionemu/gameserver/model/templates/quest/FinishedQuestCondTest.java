package com.aionemu.gameserver.model.templates.quest;

import static org.junit.jupiter.api.Assertions.*;

import java.io.StringReader;

import org.junit.jupiter.api.Test;

import jakarta.xml.bind.JAXB;

import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;

class FinishedQuestCondTest {

	@Test
	void theChosenSideSurvivesAChangeOfRewardGroup() {
		FinishedQuestCond condition = JAXB.unmarshal(new StringReader("<finished quest_id='50010' branch='2'/>"), FinishedQuestCond.class);
		assertFalse(condition.matches(null));
		QuestState quest = new QuestState(50010, QuestStatus.REWARD);
		quest.chooseReward(1);
		assertFalse(condition.matches(quest));
		quest.setStatus(QuestStatus.COMPLETE);
		quest.setQuestVar(0);
		quest.setRewardGroup(0);
		assertTrue(condition.matches(quest));
		quest.setBranch(1);
		assertFalse(condition.matches(quest));
		quest.setBranch(0);
		assertFalse(condition.matches(quest));
	}

	@Test
	void existingRewardConditionsKeepTheirZeroBasedIndex() {
		FinishedQuestCond condition = JAXB.unmarshal(new StringReader("<finished quest_id='1007' reward='0'/>"), FinishedQuestCond.class);
		QuestState quest = new QuestState(1007, QuestStatus.COMPLETE);
		quest.setBranch(1);
		assertFalse(condition.matches(quest));
		quest.setRewardGroup(0);
		assertTrue(condition.matches(quest));
		quest.setRewardGroup(1);
		assertFalse(condition.matches(quest));
	}
}
