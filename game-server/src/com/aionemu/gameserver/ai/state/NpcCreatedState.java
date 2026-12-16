package com.aionemu.gameserver.ai.state;

import com.aionemu.gameserver.ai.AIState;

/**
 * The NPC is created but not yet spawned.
 */
public final class NpcCreatedState extends NpcState {

	@Override
	public AIState aiState() {
		return AIState.CREATED;
	}
}
