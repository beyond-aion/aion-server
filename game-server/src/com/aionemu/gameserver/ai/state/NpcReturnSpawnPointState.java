package com.aionemu.gameserver.ai.state;

import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.NpcReturnTrip;
import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.ai.handler.ReturningEventHandler;
import com.aionemu.gameserver.ai.manager.WalkManager;

/**
 * The NPC walks back to its spawn point.
 */
public final class NpcReturnSpawnPointState extends NpcState {

	@Override
	public AIState aiState() {
		return AIState.RETURNING;
	}

	/** Reached a point on the way back: a walker at its route point continues its route, at the spawn point the NPC goes home, else it waits and tries again. */
	@Override
	public void onTargetReached(NpcAI ai) {
		NpcReturnTrip trip = ai.currentReturnTrip();
		if (trip == null || !ai.isCurrentReturnTrip(trip))
			return;
		boolean atReturnGoal = ai.getOwner().getMoveController().isAtReturnGoal();
		if (trip.isTimeoutClaimed()) {
			if (!atReturnGoal)
				return; // a late step arrival cannot consume a deadline that already owns the fallback
		} else if (!ai.getOwner().getMoveController().abortReturnMoveIfCurrent(trip)) {
			if (!trip.isTimeoutClaimed() || !ai.getOwner().getMoveController().isAtReturnGoal())
				return;
		}
		if (WalkManager.resumeRouteAfterReturn(ai, trip))
			return;
		if (atReturnGoal || ai.getOwner().getMoveController().isAtReturnGoal())
			ai.dispatchReturnTripBackHome(trip);
		else {
			ai.onGeneralEvent(AIEventType.NOT_AT_HOME);
			ReturningEventHandler.restartReturnMovement(ai);
		}
	}

	/** Whether the NPC is at its goal: its spawn point, or the route point of a walker. */
	@Override
	public boolean isDestinationReached(NpcAI ai) {
		return ai.getOwner().getMoveController().isAtReturnGoal();
	}
}
