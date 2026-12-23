package com.aionemu.gameserver.ai.state;

import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.handler.ThinkEventHandler;

/**
 * The NPC stands or waits.
 */
public final class NpcIdleState extends NpcState {

	@Override
	public AIState aiState() {
		return AIState.IDLE;
	}

	/** Idle: starts a walk if the NPC is a walker, else resets the heading. */
	@Override
	public void think(NpcAI ai) {
		ThinkEventHandler.thinkIdle(ai);
	}
}
