package com.aionemu.gameserver.skillengine.task;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;

/**
 * Fills a success and a failure bar step by step, the one that is full first decides the result.
 *
 * @author ATracer, synchro2, Birthright
 */
public abstract class AbstractCraftTask extends AbstractInteractionTask {

	protected static final int BAR_DELAY = 1200;
	protected static final int BAR_SPEED = 700;

	private static final int MAX_ROLL = 900;
	private static final int SUCCESS_ROLL = 600;
	private static final int BLUE_CRIT_ROLL = 60;

	protected final int skillLvlDiff;
	protected int maxSuccessValue;
	protected int maxFailureValue;
	protected int currentSuccessValue;
	protected int currentFailureValue;
	protected CraftType craftType = CraftType.NORMAL;

	protected enum CraftType {
		NORMAL(1),
		CRIT_BLUE(2),
		CRIT_PURPLE(3);

		private final int progressId;

		CraftType(int progressId) {
			this.progressId = progressId;
		}

		public int getProgressId() {
			return progressId;
		}
	}

	/**
	 * @param stepMillis
	 *          time in milliseconds between two steps, the client must have finished moving the bars by then
	 */
	protected AbstractCraftTask(Player requester, VisibleObject responder, int skillLvlDiff, int maxSuccessValue, int maxFailureValue, int stepMillis) {
		super(requester, responder);
		this.skillLvlDiff = skillLvlDiff;
		this.maxSuccessValue = maxSuccessValue;
		this.maxFailureValue = maxFailureValue;
		delay = interval = stepMillis;
	}

	@Override
	protected boolean onInteraction() {
		if (currentSuccessValue >= maxSuccessValue)
			return onSuccessFinish();
		if (currentFailureValue >= maxFailureValue) {
			onFailureFinish();
			return true;
		}
		advance();
		return false;
	}

	/**
	 * Rolls the next step and shows it to the player.
	 */
	protected final void advance() {
		analyzeInteraction();
		sendInteractionUpdate();
	}

	private void analyzeInteraction() {
		int roll = Rnd.get(1, MAX_ROLL);
		int successStep = 10 + skillLvlDiff / 2;
		craftType = CraftType.NORMAL;
		if (roll <= getPurpleCritRoll()) {
			craftType = CraftType.CRIT_PURPLE;
			currentSuccessValue += successStep * 6;
		} else if (roll <= BLUE_CRIT_ROLL) {
			craftType = CraftType.CRIT_BLUE;
			currentSuccessValue += successStep * 5 / 2;
		} else if (roll <= SUCCESS_ROLL) {
			currentSuccessValue += Rnd.get((int) (successStep * 0.7f), (int) (successStep * 1.3f));
		} else {
			int failureStep = 15 - skillLvlDiff * 3 / 4;
			currentFailureValue += failureStep > 0 ? Rnd.get((int) (failureStep * 0.8f), (int) (failureStep * 1.2f)) : getMinFailureStep();
		}
		currentSuccessValue = Math.min(currentSuccessValue, maxSuccessValue);
		currentFailureValue = Math.min(currentFailureValue, maxFailureValue);
	}

	/**
	 * @return The highest roll out of {@value #MAX_ROLL} that makes a step a purple crit
	 */
	protected abstract int getPurpleCritRoll();

	/**
	 * @return The progress of a failed step once the player's skill is too high for regular ones
	 */
	protected abstract int getMinFailureStep();

	protected abstract void sendInteractionUpdate();

	/**
	 * @return True if the task is done, false if it continues with new bars
	 */
	protected abstract boolean onSuccessFinish();

	protected abstract void onFailureFinish();
}
