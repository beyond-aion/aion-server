package com.aionemu.gameserver.ai.handler;

import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.AiLogCategory;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.NpcTimer;
import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.ai.manager.AttackManager;
import com.aionemu.gameserver.ai.manager.FollowManager;
import com.aionemu.gameserver.controllers.attack.AggroTarget;
import com.aionemu.gameserver.controllers.movement.NpcMoveController;
import com.aionemu.gameserver.controllers.movement.TargetChangePreparation;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;

/**
 * @author ATracer
 */
public class TargetEventHandler {

	/** Milliseconds the stop of a given-up target waits for a new step, see {@link NpcMoveController#abortMoveDeferStop}. */
	private static final long GIVEUP_STOP_DELAY_MS = 100;
	/** Milliseconds a fighting NPC stands after it gave up a target that went out of sight, before it chooses its next action. */
	static final long GIVE_UP_PAUSE_MS = 1000;

	public static void onTargetReached(NpcAI npcAI) {
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, AiLogCategory.MOVE, "onTargetReached");
		}
		npcAI.activeState().onTargetReached(npcAI);
	}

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
			AILogger.info(npcAI, AiLogCategory.TARGET, "onTargetTooFar");
	}

	public static void onTargetGiveup(NpcAI npcAI) {
		npcAI.clearPendingGiveUp();
		npcAI.endFlightFromTarget();
		npcAI.forgetFleeTime();
		npcAI.getOwner().getMoveController().forgetUnreachableTarget(); // the fight with this target is over: its give-ups do not carry into a later fight
		npcAI.getWorkQueue().cancelActionTimers();
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, AiLogCategory.TARGET, "onTargetGiveup");
		}
		VisibleObject target = npcAI.getOwner().getChaseTarget();
		if (target != null)
			npcAI.getOwner().getAggroList().stopHating(target);
		if (npcAI.isMoveSupported()) {
			npcAI.getOwner().getMoveController().abortMoveDeferStop(GIVEUP_STOP_DELAY_MS);
		}
		try {
			if (!npcAI.isDead())
				npcAI.think(); // the walk home starts here and reads the kind of the give-up
		} finally {
			npcAI.settleReturnKind();
		}
	}

	/**
	 * Gives up a chase target that went out of sight (see {@link AttackManager#runDeferredGiveUp}). Like {@link #onTargetGiveup} it removes the hate of the
	 * target and aborts the walk with a deferred stop, but it does not decide at once: the next decision waits {@link #GIVE_UP_PAUSE_MS} in the work queue
	 * (timer {@link NpcTimer#GIVE_UP_PAUSE}). Until then the NPC neither thinks nor attacks, unless a combat decision of a new fight is already planned, which the
	 * pause then leaves alone.
	 */
	public static void onHiddenTargetGiveup(NpcAI npcAI, Creature hidden) {
		Npc owner = npcAI.getOwner();
		npcAI.clearPendingGiveUp();
		npcAI.markInvalidTargetGiveUp(); // a hidden target cannot be attacked: the walk home that may follow accepts hate again
		npcAI.endFlightFromTarget();
		npcAI.forgetFleeTime();
		owner.getMoveController().forgetUnreachableTarget();
		npcAI.cancelCombatActions(); // no decision of the given-up fight may run during the pause
		npcAI.getWorkQueue().cancel(NpcTimer.THINK_AFTER_TARGET_LOSS);
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, AiLogCategory.TARGET, "onHiddenTargetGiveup");
		}
		owner.getAggroList().stopHating(hidden);
		npcAI.dropCombatTarget(hidden); // the hidden creature is no longer the enemy the NPC walks to or attacks, whatever its shown target is
		if (npcAI.isMoveSupported()) {
			owner.getMoveController().abortMoveDeferStop(GIVEUP_STOP_DELAY_MS);
		}
		if (!npcAI.isDead())
			npcAI.getWorkQueue().schedule(NpcTimer.GIVE_UP_PAUSE, System.currentTimeMillis() + GIVE_UP_PAUSE_MS, () -> endGiveUpPause(npcAI));
	}

	/**
	 * The end of the pause after a hidden target was given up: the NPC chooses its next action, unless it died, despawned, left the fight or already plans the
	 * decision of a new fight.
	 */
	private static void endGiveUpPause(NpcAI npcAI) {
		try {
			decideAfterGiveUpPause(npcAI);
		} finally {
			npcAI.settleReturnKind(); // the kind of the hidden target stays only while the walk home it started runs
		}
	}

	private static void decideAfterGiveUpPause(NpcAI npcAI) {
		Npc owner = npcAI.getOwner();
		if (!owner.isSpawned() || npcAI.isDead() || !npcAI.isInState(AIState.FIGHT))
			return; // dead, despawned, or the fight already ended in another way
		if (npcAI.getWorkQueue().isPending(NpcTimer.COMBAT_DECISION) || npcAI.getWorkQueue().isPending(NpcTimer.TARGET_CHANGE))
			return; // the NPC fights on already: its own decision follows
		npcAI.think();
	}

	/**
	 * Runs as the TARGET_CHANGED event in the work queue of the NPC, like the deferred target change it may plan, so it needs no lock of its own.
	 */
	public static void onTargetChange(NpcAI npcAI, Creature creature) {
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, AiLogCategory.TARGET, "onTargetChange");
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
					AILogger.info(npcAI, AiLogCategory.TARGET, "onTargetChange: target kept for " + (animationEnd - System.currentTimeMillis()) + " ms");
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

	/**
	 * Switches the fight at once to another enemy in reach that is not the most hated creature (see {@link AttackManager#targetTooFar}). Unlike
	 * {@link #onTargetChange} it does not need the enemy to be the most hated one, which the TARGET_CHANGED event would require; the rest of the switch
	 * follows the same steps: the move is prepared, the target is committed, and the next decision runs.
	 */
	public static void switchToOtherEnemy(NpcAI npcAI, Creature enemy) {
		Npc owner = npcAI.getOwner();
		VisibleObject expectedChaseTarget = owner.getChaseTarget();
		Creature expectedCombatTarget = owner.getCombatTarget();
		VisibleObject expectedShownTarget = owner.getTarget();
		TargetChangePreparation preparation = owner.getMoveController().prepareForTargetChange();
		try {
			if (npcAI.isInState(AIState.FIGHT) && owner.isSpawned() && !npcAI.isDead() && enemy.isSpawned() && !enemy.isDead()
				&& npcAI.commitOtherEnemyCombatTarget(expectedCombatTarget, expectedChaseTarget, expectedShownTarget, enemy)) {
				owner.clearAttackedCount();
				owner.getGameStats().renewLastChangeTargetTime();
				npcAI.cancelDeferredCombatTargetChange();
			}
		} finally {
			try {
				owner.getMoveController().onTargetChanged(preparation, owner.getChaseTarget());
			} finally {
				npcAI.requestCombatAction();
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
