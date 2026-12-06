package com.aionemu.gameserver.ai.handler;

import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.AISubState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.ai.manager.FollowManager;
import com.aionemu.gameserver.controllers.attack.AggroTarget;
import com.aionemu.gameserver.controllers.movement.NpcMoveController;
import com.aionemu.gameserver.controllers.movement.TargetChangePreparation;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;

/**
 * @author ATracer
 */
public class TargetEventHandler {

	/** Milliseconds the stop of a given-up target waits for a new step, see {@link NpcMoveController#abortMoveDeferStop}. */
	private static final long GIVEUP_STOP_DELAY_MS = 100;

	/**
	 * @param npcAI
	 */
	public static void onTargetReached(NpcAI npcAI) {
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, "onTargetReached");
		}
		npcAI.activeState().onTargetReached(npcAI);
	}

	/**
	 * @param npcAI
	 */
	public static void onTargetTooFar(NpcAI npcAI) {
		logTargetTooFar(npcAI);
		npcAI.activeState().onTargetTooFar(npcAI);
	}

	/** Executes the follow branch selected by an NPC behavior pattern. */
	public static void onFollowingTargetTooFar(NpcAI npcAI) {
		logTargetTooFar(npcAI);
		handleFollowingTargetTooFar(npcAI);
	}

	public static void handleFollowingTargetTooFar(NpcAI npcAI) {
		FollowManager.targetTooFar(npcAI);
	}

	private static void logTargetTooFar(NpcAI npcAI) {
		if (npcAI.isLogging())
			AILogger.info(npcAI, "onTargetTooFar");
	}

	/**
	 * @param npcAI
	 */
	public static void onTargetGiveup(NpcAI npcAI) {
		npcAI.endFlightFromTarget();
		npcAI.forgetFleeTime();
		npcAI.getOwner().getMoveController().forgetUnreachableTarget(); // the fight with this target is over: its give-ups do not carry into a later fight
		npcAI.getWorkQueue().cancelActionTimers();
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, "onTargetGiveup");
		}
		VisibleObject target = npcAI.getOwner().getChaseTarget();
		if (target != null) {
			if (npcAI.getSubState() == AISubState.TARGET_LOST)
				npcAI.setSubStateIfNot(AISubState.NONE);
			npcAI.getOwner().getAggroList().stopHating(target);
		}
		if (npcAI.isMoveSupported()) {
			npcAI.getOwner().getMoveController().abortMoveDeferStop(GIVEUP_STOP_DELAY_MS);
		}
		if (!npcAI.isDead())
			npcAI.think();
	}

	/**
	 * Runs as the TARGET_CHANGED event in the work queue of the NPC, like the deferred target change it may plan, so it needs no lock of its own.
	 */
	public static void onTargetChange(NpcAI npcAI, Creature creature) {
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, "onTargetChange");
		}
		if (npcAI.isInState(AIState.FIGHT)) {
			if (!npcAI.getOwner().isSpawned() || npcAI.isDead())
				return;
			VisibleObject expectedChaseTarget = npcAI.getOwner().getChaseTarget();
			Creature expectedCombatTarget = npcAI.getOwner().getCombatTarget();
			VisibleObject expectedShownTarget = npcAI.getOwner().getTarget();
			if (!creature.isSpawned() || creature.isDead() || creature != npcAI.getOwner().getAggroList().getTarget(AggroTarget.MOST_HATED)) {
				npcAI.requestCombatAction(); // the selected target changed before this event could be applied; decide again
				return;
			}
			// the NPC keeps its target until the animation of its last skill is over (cast time + animation length)
			long animationEnd = npcAI.getOwner().getGameStats().getAnimationEnd();
			if (System.currentTimeMillis() < animationEnd) {
				if (npcAI.isLogging())
					AILogger.info(npcAI, "onTargetChange: target kept for " + (animationEnd - System.currentTimeMillis()) + " ms");
				npcAI.deferCombatTargetChange(animationEnd, () -> {
					try {
						if (npcAI.isInState(AIState.FIGHT) && npcAI.getOwner().isSpawned() && !npcAI.isDead()
							&& creature.isSpawned() && !creature.isDead()
							&& creature.equals(npcAI.getOwner().getAggroList().getTarget(AggroTarget.MOST_HATED)))
							npcAI.onCreatureEvent(AIEventType.TARGET_CHANGED, creature);
					} finally {
						if (npcAI.isInState(AIState.FIGHT) && npcAI.getOwner().isSpawned() && !npcAI.isDead())
							npcAI.requestCombatAction();
					}
				});
				return;
			}
			TargetChangePreparation preparation = npcAI.getOwner().getMoveController().prepareForTargetChange();
			try {
				if (npcAI.isInState(AIState.FIGHT) && npcAI.getOwner().isSpawned() && !npcAI.isDead()
					&& creature.isSpawned() && !creature.isDead()
					&& creature == npcAI.getOwner().getAggroList().getTarget(AggroTarget.MOST_HATED)
					&& npcAI.getOwner().getController().changeCombatTarget(expectedCombatTarget, expectedChaseTarget, expectedShownTarget, creature))
					npcAI.cancelDeferredCombatTargetChange();
			} finally {
				try {
					npcAI.getOwner().getMoveController().onTargetChanged(preparation, npcAI.getOwner().getChaseTarget());
				} finally {
					npcAI.requestCombatAction();
				}
			}
		}
	}

	public static void checkAggro(NpcAI npcAI) {
		npcAI.getOwner().getKnownList().forEachObject(obj -> {
			if (obj instanceof Creature)
				CreatureEventHandler.checkAggro(npcAI, (Creature) obj);
		});
	}
}
