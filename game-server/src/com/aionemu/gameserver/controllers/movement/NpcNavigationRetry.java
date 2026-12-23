package com.aionemu.gameserver.controllers.movement;

import com.aionemu.gameserver.ai.NpcTimer;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;

final class NpcNavigationRetry {

	/**
	 * Milliseconds a failed navigation waits before it searches again: one step.
	 */
	static final long RETRY_DELAY_MS = Math.round(NpcNavigator.STEP_FACTOR * 1000);

	private final Npc owner;
	private final NpcMoveGoal goal;
	private final NpcMoveTimers timers;
	private final Runnable onRetryDue;

	/**
	 * Earliest time in milliseconds of the next navigation attempt after a failed one, or 0 when no wait applies. Set in
	 * {@link NpcMoveController#moveWithNavigation} and read in {@link NpcMoveController#navigationTick}.
	 */
	private long retryNotBeforeMs;
	/**
	 * The goal of the failed navigation attempt that {@link #retryNotBeforeMs} belongs to: the destination kind, the target object (for
	 * {@link Destination#TARGET_OBJECT}) and the point (for the other kinds). The wait applies only while the NPC still has this goal, so a
	 * new target or a new point is searched at once.
	 */
	private Destination failedDestination;
	private VisibleObject failedTarget;
	private float failedPointX;
	private float failedPointY;
	private float failedPointZ;

	NpcNavigationRetry(Npc owner, NpcMoveGoal goal, NpcMoveTimers timers, Runnable onRetryDue) {
		this.owner = owner;
		this.goal = goal;
		this.timers = timers;
		this.onRetryDue = onRetryDue;
	}

	/** Whether a search for a failed goal waits for its retry. */
	boolean isRetryPending() {
		return timers.isPending(NpcTimer.PATH_RETRY);
	}

	/**
	 * Schedules the failed goal to be searched again at its own deadline, without waiting for a later validation tick.
	 */
	void scheduleAtDeadline() {
		long delayMs = Math.max(1, retryNotBeforeMs - System.currentTimeMillis());
		schedule(delayMs);
	}

	void schedule(long delayMs) {
		timers.schedule(NpcTimer.PATH_RETRY, delayMs, onRetryDue);
	}

	/** Cancels a pending path retry; the remembered failure stays. */
	void cancel() {
		timers.cancel(NpcTimer.PATH_RETRY);
	}

	/** Cancels a pending path retry and forgets the remembered failure. */
	void clear() {
		cancel();
		retryNotBeforeMs = 0;
		failedDestination = null;
		failedTarget = null;
		failedPointX = 0;
		failedPointY = 0;
		failedPointZ = 0;
	}

	/**
	 * Records the goal of a failed navigation attempt and sets the time before which the next search waits. The caller schedules the retry.
	 */
	void recordFailedGoal() {
		retryNotBeforeMs = System.currentTimeMillis() + RETRY_DELAY_MS;
		failedDestination = goal.destination();
		failedTarget = owner.getChaseTarget();
		failedPointX = goal.pointX();
		failedPointY = goal.pointY();
		failedPointZ = goal.pointZ();
	}

	/**
	 * Whether the NPC still has the goal of its last failed navigation attempt: the same destination kind, and the same target object or
	 * the same point.
	 */
	boolean hasFailedGoal() {
		if (goal.destination() != failedDestination) {
			return false;
		}
		if (goal.destination() == Destination.TARGET_OBJECT) {
			return owner.getChaseTarget() == failedTarget;
		}
		return goal.pointX() == failedPointX && goal.pointY() == failedPointY && goal.pointZ() == failedPointZ;
	}

	boolean isWaiting() {
		return System.currentTimeMillis() < retryNotBeforeMs && hasFailedGoal();
	}

	boolean isBeforeRetryTime() {
		return System.currentTimeMillis() < retryNotBeforeMs;
	}

	long remainingWaitMs(long now) {
		return Math.max(0, retryNotBeforeMs - now);
	}
}
