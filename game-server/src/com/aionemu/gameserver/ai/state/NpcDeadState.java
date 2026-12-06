package com.aionemu.gameserver.ai.state;

import com.aionemu.gameserver.ai.AIState;

/**
 * The NPC is dead.
 */
public final class NpcDeadState extends NpcState {

	@Override
	public AIState aiState() {
		return AIState.DIED;
	}
}
