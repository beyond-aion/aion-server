package com.aionemu.gameserver.ai;

/**
 * One continuous return-home attempt, reused across path-failure and arrival retries. Its one-shot marks are plain fields: every reader and writer runs
 * inside the work queue of the NPC (the NOT_AT_HOME, ATTACK and BACK_HOME handlers, the RETURN_DEADLINE and MOVE_ACTION timers, the movement code that
 * reports the arrival, and the return methods of the move controller, which hand calls from outside to the work queue). The work queue hands them from one
 * owning thread to the next under its lock.
 *
 * The kind is fixed at the start. The blocked mark is set when a movement-restricting effect hits the NPC during the trip, from the thread that applies
 * the effect, so it is volatile.
 */
public final class NpcReturnTrip {
	private final ReturnKind kind;
	private final long deadlineAt;
	private volatile boolean blocked;
	private boolean timeoutScheduled;
	private boolean timeoutClaimed;
	private boolean completionClaimed;
	/** The completion context of one BACK_HOME dispatch can be consumed once. */
	private boolean completionContextConsumed;

	NpcReturnTrip(ReturnKind kind, long deadlineAt) {
		this.kind = kind;
		this.deadlineAt = deadlineAt;
	}

	public ReturnKind kind() {
		return kind;
	}

	/** The return deadline; only meaningful for a {@link ReturnKind#RUN_HOME} trip. */
	public long deadlineAt() {
		return deadlineAt;
	}

	/**
	 * True when the deadline has come. Only a run home has a deadline; a walk home never counts as past its deadline, whatever the time.
	 */
	public boolean isDeadlinePassed(long now) {
		return kind == ReturnKind.RUN_HOME && now >= deadlineAt;
	}

	/** True once a movement-restricting effect hit the NPC during this trip. A blocked NPC waits for its teleport and does not fight. */
	public boolean isBlocked() {
		return blocked;
	}

	void block() {
		blocked = true;
	}

	/** Returns true only for the first call: the deadline timer of this trip is scheduled once. */
	public boolean markTimeoutScheduled() {
		if (timeoutScheduled)
			return false;
		timeoutScheduled = true;
		return true;
	}

	/** Returns true only for the first call: the return-goal fallback of this trip runs once. */
	boolean claimTimeout() {
		if (timeoutClaimed)
			return false;
		timeoutClaimed = true;
		return true;
	}

	/** Returns true only for the first call: the trip is completed once, at the route point or at home. */
	boolean claimCompletion() {
		if (completionClaimed)
			return false;
		completionClaimed = true;
		return true;
	}

	public boolean isTimeoutClaimed() {
		return timeoutClaimed;
	}

	/** Returns false if the completion context was already consumed, otherwise consumes it and returns true. */
	boolean consumeCompletionContext() {
		if (completionContextConsumed)
			return false;
		completionContextConsumed = true;
		return true;
	}
}
