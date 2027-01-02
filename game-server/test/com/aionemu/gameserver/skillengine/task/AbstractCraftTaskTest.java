package com.aionemu.gameserver.skillengine.task;

import static org.junit.jupiter.api.Assertions.*;

import java.util.EnumMap;
import java.util.IntSummaryStatistics;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.skillengine.task.AbstractCraftTask.CraftType;

class AbstractCraftTaskTest {

	private static final int STEPS = 200_000;
	private static final int ENDLESS = Integer.MAX_VALUE;

	@Test
	void stepsWithoutSkillAdvantage() {
		Steps steps = roll(new TestTask(0, 6, 1));
		assertRange(steps.success.get(CraftType.NORMAL), 7, 13, 0.6);
		assertRange(steps.success.get(CraftType.CRIT_BLUE), 25, 25, 0.06);
		assertRange(steps.success.get(CraftType.CRIT_PURPLE), 60, 60, 0.0067);
		assertRange(steps.failure, 12, 18, 0.3333);
	}

	@Test
	void skillAdvantageGrowsSuccessAndShrinksFailure() {
		Steps steps = roll(new TestTask(10, 0, 0));
		assertRange(steps.success.get(CraftType.NORMAL), 10, 19, 0.6);
		assertRange(steps.success.get(CraftType.CRIT_BLUE), 37, 37, 0.0667);
		assertFalse(steps.success.containsKey(CraftType.CRIT_PURPLE));
		assertRange(steps.failure, 6, 9, 0.3333);
	}

	@Test
	void failedStepsWithHighSkillUseTheMinimum() {
		assertRange(roll(new TestTask(20, 6, 1)).failure, 1, 1, 0.3333);
		assertRange(roll(new TestTask(20, 0, 0)).failure, 0, 0, 0.3333);
	}

	@Test
	void fullBarEndsTheTaskOneStepLater() {
		TestTask success = new TestTask(0, 0, 0, 1, ENDLESS);
		while (success.currentSuccessValue == 0)
			assertFalse(success.onInteraction());
		assertEquals(1, success.currentSuccessValue);
		assertNull(success.succeeded);
		assertTrue(success.onInteraction());
		assertEquals(true, success.succeeded);

		TestTask failure = new TestTask(0, 0, 0, ENDLESS, 1);
		while (failure.currentFailureValue == 0)
			assertFalse(failure.onInteraction());
		assertEquals(1, failure.currentFailureValue);
		assertTrue(failure.onInteraction());
		assertEquals(false, failure.succeeded);
	}

	private static void assertRange(IntSummaryStatistics steps, int min, int max, double share) {
		assertEquals(min, steps.getMin());
		assertEquals(max, steps.getMax());
		assertEquals(share, (double) steps.getCount() / STEPS, 0.01);
	}

	private static Steps roll(TestTask task) {
		Steps steps = new Steps(new EnumMap<>(CraftType.class), new IntSummaryStatistics());
		for (int i = 0; i < STEPS; i++) {
			task.currentSuccessValue = 0;
			task.currentFailureValue = -1; // tells failed steps without progress from successful ones
			task.advance();
			if (task.currentSuccessValue > 0)
				steps.success.computeIfAbsent(task.craftType, t -> new IntSummaryStatistics()).accept(task.currentSuccessValue);
			else
				steps.failure.accept(task.currentFailureValue + 1);
		}
		return steps;
	}

	private record Steps(Map<CraftType, IntSummaryStatistics> success, IntSummaryStatistics failure) {}

	private static class TestTask extends AbstractCraftTask {

		private final int purpleCritRoll, minFailureStep;
		private Boolean succeeded;

		private TestTask(int skillLvlDiff, int purpleCritRoll, int minFailureStep) {
			this(skillLvlDiff, purpleCritRoll, minFailureStep, ENDLESS, ENDLESS);
		}

		private TestTask(int skillLvlDiff, int purpleCritRoll, int minFailureStep, int maxSuccessValue, int maxFailureValue) {
			super(null, null, skillLvlDiff, maxSuccessValue, maxFailureValue, BAR_DELAY);
			this.purpleCritRoll = purpleCritRoll;
			this.minFailureStep = minFailureStep;
		}

		@Override
		protected int getPurpleCritRoll() {
			return purpleCritRoll;
		}

		@Override
		protected int getMinFailureStep() {
			return minFailureStep;
		}

		@Override
		protected void sendInteractionUpdate() {}

		@Override
		protected boolean onSuccessFinish() {
			succeeded = true;
			return true;
		}

		@Override
		protected void onFailureFinish() {
			succeeded = false;
		}

		@Override
		protected void onInteractionStart() {}

		@Override
		protected void onInteractionAbort() {}

		@Override
		protected void onInteractionFinish() {}
	}
}
