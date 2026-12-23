package com.aionemu.gameserver.controllers.movement;

import com.aionemu.gameserver.model.gameobjects.VisibleObject;

final class NpcGiveUpTracker {

	/** Consecutive failed attempts before the walk gives up. */
	static final int MAX_ATTEMPTS_IN_A_ROW = 3;

	/**
	 * The one-shot signal of the walk, raised by {@link NpcMoveController#moveWithNavigation} and taken by {@link NpcMoveController#advanceStep} when its
	 * step state is complete.
	 */
	private MoveSignal signal = MoveSignal.NONE;
	/**
	 * How often in a row the path to the point ended before the point (a partial path). Reset when the walk is reset and when a new point is
	 * set.
	 */
	private byte partialPaths;
	/**
	 * How often in a row the walk stood still without a step while the AI did not count its goal as reached. Reset when a step starts and when the walk
	 * is reset.
	 */
	private byte standstillRetries;
	/**
	 * The target whose chase the walk gave up in a row without reaching it, or null.
	 */
	private VisibleObject unreachableTarget;
	/**
	 * How often in a row the chase of {@link #unreachableTarget} was given up.
	 */
	private byte unreachableGiveUps;

	void markPointUnreachable() {
		raise(MoveSignal.POINT_UNREACHABLE);
	}

	void setPointUnreachable(boolean value) {
		if (value) {
			markPointUnreachable();
		} else if (signal == MoveSignal.POINT_UNREACHABLE) {
			signal = MoveSignal.NONE;
		}
	}

	void markArrivedHome() {
		raise(MoveSignal.ARRIVED_HOME);
	}

	void markChaseFailed() {
		raise(MoveSignal.CHASE_FAILED);
	}

	MoveSignal take() {
		MoveSignal taken = signal;
		signal = MoveSignal.NONE;
		return taken;
	}

	private void raise(MoveSignal next) {
		if (next.ordinal() > signal.ordinal()) {
			signal = next;
		}
	}

	boolean countPartialPathReachedLimit() {
		if (partialPaths < MAX_ATTEMPTS_IN_A_ROW) {
			partialPaths = (byte) (partialPaths + 1);
		}
		return partialPaths >= MAX_ATTEMPTS_IN_A_ROW;
	}

	void resetPartialPaths() {
		partialPaths = 0;
	}

	boolean countStandstillRetryExceedsLimit() {
		if (standstillRetries < MAX_ATTEMPTS_IN_A_ROW + 1) {
			standstillRetries = (byte) (standstillRetries + 1);
		}
		return standstillRetries > MAX_ATTEMPTS_IN_A_ROW;
	}

	void resetStandstillRetries() {
		standstillRetries = 0;
	}

	boolean recordChaseGiveUp(VisibleObject target) {
		unreachableGiveUps = (byte) (target != null && target == unreachableTarget ? unreachableGiveUps + 1 : 1);
		unreachableTarget = target;
		boolean hopeless = unreachableGiveUps >= MAX_ATTEMPTS_IN_A_ROW;
		if (hopeless) {
			unreachableTarget = null;
			unreachableGiveUps = 0;
		}
		return hopeless;
	}

	void forgetUnreachableTarget() {
		unreachableTarget = null;
		unreachableGiveUps = 0;
	}

	void resetForWalkReset() {
		signal = MoveSignal.NONE;
		partialPaths = 0;
		standstillRetries = 0;
	}
}
