package com.aionemu.gameserver.ai.state;

import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.handler.FollowEventHandler;
import com.aionemu.gameserver.ai.handler.TargetEventHandler;

/**
 * The NPC follows a creature.
 */
public final class NpcFollowState extends NpcState {

	@Override
	public AIState aiState() {
		return AIState.FOLLOWING;
	}

	/** Reached the followed creature's position: stop moving. */
	@Override
	public void onTargetReached(NpcAI ai) {
		ai.getOwner().getMoveController().abortMove();
	}

	/** The followed creature is too far: the follow manager moves the NPC after it. */
	@Override
	public void onTargetTooFar(NpcAI ai) {
		TargetEventHandler.handleFollowingTargetTooFar(ai);
	}

	/** Whether the NPC is in follow range of its target. */
	@Override
	public boolean isDestinationReached(NpcAI ai) {
		return FollowEventHandler.isInRange(ai, ai.getOwner().getTarget());
	}
}
