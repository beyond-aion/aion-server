package com.aionemu.gameserver.ai.state;

import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.AISubState;
import com.aionemu.gameserver.ai.NpcAI;

/**
 * One state of an NPC on its state stack. Only the top state of
 * the stack is active. A state is entered when it becomes the top state and left when it stops being the top state.
 */
public abstract class NpcState {

	/** The detail of this state (for example WALK_RANDOM or WALK_PATH while walking); NONE by default. A new state starts without detail. */
	private volatile AISubState detail = AISubState.NONE;

	/** The AI state that handlers and scripts see while this state is the top state. */
	public abstract AIState aiState();

	/** The detail of this state, see {@link #setDetail(AISubState)}. */
	public AISubState detail() {
		return detail;
	}

	/** Sets the detail of this state; NONE clears it. The detail is lost when the state is replaced, because the next state starts without detail. */
	public void setDetail(AISubState detail) {
		this.detail = detail;
	}

	/**
	 * Whether this is a temporary state, which lies on top of another state for a short action (like a skill use). Temporary states are removed
	 * before the state below is replaced.
	 */
	public boolean isTemporary() {
		return false;
	}

	/**
	 * The state this temporary state lies on, which is not left while it is on top; null for a state that lies on none. The skill use and the flight from
	 * a flying target return it.
	 */
	public NpcState below() {
		return null;
	}

	/** Called when this state becomes the top state. */
	public void onEnter(NpcAI ai) {
	}

	/** Called when this state stops being the top state (it is popped or replaced). */
	public void onExit(NpcAI ai) {
	}

	/** Called when the NPC reached the goal of its walk in this state. Default: nothing. */
	public void onTargetReached(NpcAI ai) {
	}

	/** Called when the NPC's target is out of reach in this state. Default: nothing but a log line. */
	public void onTargetTooFar(NpcAI ai) {
		if (ai.isLogging())
			AILogger.info(ai, "default onTargetTooFar");
	}

	/** Whether the NPC reached the goal of its walk in this state. Default: true (the NPC does not walk). */
	public boolean isDestinationReached(NpcAI ai) {
		return true;
	}

	/** Thinks in this state (decides what to do next while the NPC's map region is active). Default: nothing. */
	public void think(NpcAI ai) {
	}

	/** The state object for an AI state, used when the top state is replaced by setStateIfNot. */
	public static NpcState forAiState(AIState state) {
		return switch (state) {
			case CREATED -> new NpcCreatedState();
			case DIED -> new NpcDeadState();
			case DESPAWNED -> new NpcDespawnedState();
			case IDLE -> new NpcIdleState();
			case FIGHT -> new NpcAttackState();
			case FEAR -> new NpcFearState();
			case FLEE -> throw new IllegalArgumentException("the flight from a flying target needs its target and deadline, see FleeFromTarget.start");
			case CONFUSE -> new NpcConfuseState();
			case FOLLOWING -> new NpcFollowState();
			case WALKING -> new NpcWayPointWalkState();
			case FORCED_WALKING -> new NpcPointWalkState();
			case RETURNING -> new NpcReturnSpawnPointState();
		};
	}
}
