package com.aionemu.gameserver.ai.state;

import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.NpcAI;

/**
 * The NPC walks around confused.
 */
public final class NpcConfuseState extends NpcState {

	@Override
	public AIState aiState() {
		return AIState.CONFUSE;
	}

	@Override
	public void onTargetReached(NpcAI ai) {
		ai.getOwner().getMoveController().abortMove();
	}

	@Override
	public void onTargetTooFar(NpcAI ai) {
	}

	@Override
	public boolean isDestinationReached(NpcAI ai) {
		return ai.getOwner().getMoveController().isAtWalkPoint();
	}
}
