package com.aionemu.gameserver.ai.state;

import com.aionemu.gameserver.ai.AISubState;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.manager.WalkManager;

/**
 * The NPC walks to a given point.
 */
public final class NpcPointWalkState extends NpcState {

	@Override
	public AIState aiState() {
		return AIState.FORCED_WALKING;
	}

	/** Reached the given point: the walk manager continues with the next step. */
	@Override
	public void onTargetReached(NpcAI ai) {
		WalkManager.targetReached(ai);
	}

	/** Whether the NPC reached the given point (or talks, which ends the walk). */
	@Override
	public boolean isDestinationReached(NpcAI ai) {
		return ai.getSubState() == AISubState.TALK || WalkManager.isArrivedAtPoint(ai);
	}
}
