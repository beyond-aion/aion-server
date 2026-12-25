package com.aionemu.gameserver.ai.state;

import com.aionemu.gameserver.ai.AISubState;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.handler.TargetEventHandler;
import com.aionemu.gameserver.ai.manager.WalkManager;

/**
 * The NPC walks its route or randomly around its spawn point.
 */
public final class NpcWayPointWalkState extends NpcState {

	@Override
	public AIState aiState() {
		return AIState.WALKING;
	}

	/** Reached the walk point: continues the walk and checks for enemies around. */
	@Override
	public void onTargetReached(NpcAI ai) {
		// the aggro check comes before the next route step, so an NPC that starts a fight here does not walk on
		if (ai.isInState(AIState.WALKING) && ai.isInSubState(AISubState.WALK_PATH))
			ai.getOwner().updateKnownlist();
		TargetEventHandler.checkAggro(ai);
		WalkManager.targetReached(ai);
	}

	/** Whether the NPC reached its walk point (or talks, which ends the walk). */
	@Override
	public boolean isDestinationReached(NpcAI ai) {
		return ai.getSubState() == AISubState.TALK || WalkManager.isArrivedAtPoint(ai);
	}
}
