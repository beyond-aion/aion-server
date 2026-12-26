package com.aionemu.gameserver.questEngine.handlers.models.xmlQuest.operations;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.questEngine.model.QuestEnv;

class QuestOperationsTest {

	@Test
	void refusedTimerStopsTheStepAndConsumesTheEvent() {
		QuestOperations operations = new QuestOperations();
		operations.override = false;
		operations.operations = List.of(new AddTimerOperation() {
			@Override
			public boolean doOperate(QuestEnv env) {
				return false;
			}
		}, new SetQuestVarOperation() {
			@Override
			public boolean doOperate(QuestEnv env) {
				return fail("A refused timer must not advance the quest");
			}
		});

		assertTrue(operations.operate(new QuestEnv(null, null, 1)));
	}
}
