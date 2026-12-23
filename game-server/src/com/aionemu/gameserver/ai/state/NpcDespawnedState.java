package com.aionemu.gameserver.ai.state;

import com.aionemu.gameserver.ai.AIState;

/**
 * The NPC is despawned.
 */
public final class NpcDespawnedState extends NpcState {

	@Override
	public AIState aiState() {
		return AIState.DESPAWNED;
	}
}
