package com.aionemu.gameserver.ai.manager;

import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.AttackIntention;
import com.aionemu.gameserver.ai.FleeFromTarget;
import com.aionemu.gameserver.ai.FlyingTargetResponse;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.ai.handler.TargetEventHandler;
import com.aionemu.gameserver.ai.state.NpcFleeState;
import com.aionemu.gameserver.controllers.attack.AggroTarget;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.utils.PositionUtil;

/**
 * @author ATracer
 */
public class AttackManager {

	public static void startAttacking(NpcAI npcAI) {
		npcAI.cancelCombatActions();
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, "AttackManager: startAttacking");
		}
		npcAI.getOwner().getGameStats().setFightStartingTime();
		VisibleObject target = npcAI.getOwner().getTarget();
		if (target instanceof Creature) // may be null at this point (-> triggering then TARGET_GIVEUP)
			EmoteManager.emoteStartAttacking(npcAI.getOwner(), (Creature) target);
		npcAI.requestCombatAction();
	}

	/** Executes the established manager behavior for a selected attack intention. */
	public static void executeAttackIntention(NpcAI npcAI, AttackIntention attackIntention) {
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, "AttackManager: chooseAttack " + attackIntention);
		}
		if (!npcAI.isInState(AIState.FIGHT) || !npcAI.canThink()) {
			return;
		}
		switch (attackIntention) {
			case SIMPLE_ATTACK:
				SimpleAttackManager.performAttack(npcAI);
				break;
			case RETRY:
				npcAI.requestCombatAction();
				break;
			case SKILL_ATTACK:
				SkillAttackManager.performAttack(npcAI);
				break;
			case FINISH_ATTACK:
				npcAI.think();
				break;
		}
	}

	public static void targetTooFar(NpcAI npcAI) {
		Npc npc = npcAI.getOwner();
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, "AttackManager: attackTimeDelta " + npc.getGameStats().getLastAttackTimeDelta());
		}

		// The NPC stands still while the animation of its last skill plays: it neither chases nor switches its target then
		if (npc.getGameStats().getAnimationEnd() > System.currentTimeMillis()) {
			npc.getMoveController().abortMove();
			if (npcAI.isLogging())
				AILogger.info(npcAI, "AttackManager: no chase during skill animation");
			npcAI.requestCombatAction();
			return;
		}

		// switch target if there is more hated creature
		if (npc.getGameStats().getLastChangeTargetTimeDelta() > 5) {
			Creature mostHated = npc.getAggroList().getTarget(AggroTarget.MOST_HATED);
			if (mostHated != null && !mostHated.equals(npc.getChaseTarget())) {
				if (npcAI.isLogging()) {
					AILogger.info(npcAI, "AttackManager: switching target during chase");
				}
				npcAI.onCreatureEvent(AIEventType.TARGET_CHANGED, mostHated);
				return;
			}
		}
		VisibleObject lostTarget = npc.getChaseTarget();
		if (lostTarget == null) {
			if (npcAI.pendingHiddenTarget() != null) {
				npcAI.requestCombatAction(); // the hidden target is given up by the decision or at the end of the running step, with its pause
				return;
			}
			npcAI.onGeneralEvent(AIEventType.TARGET_GIVEUP);
			return;
		}
		if (lostTarget instanceof Creature lost && (lost.isDead() || !lost.isSpawned())) {
			npcAI.requestCombatAction(); // the decision switches to the most hated creature or gives up
			return;
		}
		if (!npc.canSee(lostTarget)) {
			// a creature that went into hide is given up at the end of the running step, or at once when no step runs; see giveUpHiddenTarget
			if (lostTarget instanceof Creature hiddenCreature)
				npcAI.deferHiddenTargetGiveup(hiddenCreature);
			else
				npcAI.onGeneralEvent(AIEventType.TARGET_GIVEUP);
			return;
		}
		if (checkGiveupDistance(npcAI)) {
			npcAI.onGeneralEvent(AIEventType.TARGET_GIVEUP);
			return;
		}
		// the one place where a flying target that no attack reaches is decided on: flee, wait, or chase underneath as before
		if (lostTarget instanceof Creature flyingCandidate) {
			FlyingTargetResponse response = FleeFromTarget.responseFor(npcAI, flyingCandidate);
			if (response == FlyingTargetResponse.FLEE) {
				Creature other = otherReachableEnemy(npc, flyingCandidate);
				if (other != null) {
					// another enemy in reach: no flight, the fight goes on against it
					TargetEventHandler.switchToOtherEnemy(npcAI, other);
					return;
				}
				FleeFromTarget.start(npcAI, flyingCandidate, false);
				return;
			}
			if (response == FlyingTargetResponse.WAIT) {
				npcAI.requestCombatAction();
				return;
			}
		}
		if (npcAI.isMoveSupported()) {
			VisibleObject target = npc.getChaseTarget();
			if (!npc.isSpawned() || npc.isDead() || !npcAI.isInState(AIState.FIGHT)
				|| target == null || !npc.canSee(target))
				return;
			if (npc.getGameStats().getAnimationEnd() > System.currentTimeMillis()) {
				npcAI.requestCombatAction();
				return;
			}
			npcAI.continueCombatChase();
			return;
		}
		npcAI.onGeneralEvent(AIEventType.TARGET_GIVEUP);
	}

	/**
	 * The flying-target decision at the end of a chase step, before the next step starts.
	 * A fighting NPC whose chase target flies and that the normal attack cannot get at (see {@link FleeFromTarget#canAttackGetAt}) starts its flight
	 * here, and its first flee step starts at once. Anything else returns false and the chase goes on as before. A target that does not fly costs nothing
	 * more than the state and flying checks.
	 *
	 * @return true if the chase step must end here without starting another step: the flight started now, or it began during this step (its first flee
	 *         step is due at this step end, see {@link FleeFromTarget#wakeUpAt})
	 */
	public static boolean flightAtChaseStepEnd(NpcAI npcAI) {
		if (npcAI.activeState() instanceof NpcFleeState)
			return true;
		Npc npc = npcAI.getOwner();
		boolean fighting = npcAI.isInState(AIState.FIGHT);
		boolean targetFlying = npc.getChaseTarget() instanceof Creature target && target.isInFlyingState();
		if (!FleeFromTarget.chaseStepEndMayDecide(fighting, targetFlying) || !(npc.getChaseTarget() instanceof Creature target))
			return false;
		if (!npc.isSpawned() || npc.isDead() || target.isDead() || !target.isSpawned())
			return false;
		if (FleeFromTarget.responseFor(npcAI, target) != FlyingTargetResponse.FLEE)
			return false;
		if (otherReachableEnemy(npc, target) != null)
			return false; // another enemy in reach: no flight here; the chase goes on, and the next too-far check of the flier switches to that enemy
		FleeFromTarget.start(npcAI, target, true);
		return true;
	}

	/** The ranks by hate that {@link #otherReachableEnemy} looks at, the most hated first. */
	private static final AggroTarget[] OTHER_ENEMY_RANKS = {AggroTarget.MOST_HATED, AggroTarget.SECOND_MOST_HATED, AggroTarget.THIRD_MOST_HATED};

	/**
	 * The enemy the NPC fights besides the given flying target: the first of the most hated, second and third most hated creatures in sight that is not the
	 * flying target and that the normal attack can get at (see {@link #isAttackable}). Null when no such creature is left. A flight starts only when this
	 * is null, and the flight's end goes on against the enemy found.
	 */
	public static Creature otherReachableEnemy(Npc npc, Creature flyingTarget) {
		for (AggroTarget rank : OTHER_ENEMY_RANKS) {
			Creature candidate = npc.getAggroList().getTarget(rank);
			if (candidate != null && !candidate.equals(flyingTarget) && isAttackable(npc, candidate))
				return candidate;
		}
		return null;
	}

	/**
	 * Whether the normal attack can get at the creature: any creature that does not fly, and a flying one that the attack reaches (see
	 * {@link FleeFromTarget#canAttackGetAt}). The same rule starts a flight from a flying target, see {@link FleeFromTarget#responseFor}.
	 */
	private static boolean isAttackable(Npc npc, Creature creature) {
		return !(creature.isInFlyingState() && !FleeFromTarget.canAttackGetAt(npc, creature));
	}

	/**
	 * Gives up the chase target that went out of sight, if one is pending (see {@link NpcAI#deferHiddenTargetGiveup}). The hate of the target is removed,
	 * the walk is aborted with a deferred stop, and the next decision waits for the pause (see {@link TargetEventHandler#onHiddenTargetGiveup}). A target
	 * that came back into sight, or a fight that ended meanwhile, drops the pending give-up without any action, so the normal rules decide.
	 *
	 * @return true if the give-up ran
	 */
	public static boolean giveUpHiddenTarget(NpcAI npcAI) {
		Creature hidden = npcAI.pendingHiddenTarget();
		if (hidden == null)
			return false;
		Npc npc = npcAI.getOwner();
		if (!npcAI.isInState(AIState.FIGHT) || !npc.isSpawned() || npc.isDead() || hidden.isDead() || !hidden.isSpawned() || npc.canSee(hidden)) {
			npcAI.clearPendingHiddenTarget();
			return false;
		}
		TargetEventHandler.onHiddenTargetGiveup(npcAI, hidden);
		return true;
	}

	/** The give-up rules of distance and home, also used while the NPC flees from a flying target. */
	public static boolean checkGiveupDistance(NpcAI npcAI) {
		Npc npc = npcAI.getOwner();
		// if target run away too far
		VisibleObject target = npc.getChaseTarget();
		if (target != null) {
			if (npcAI.isLogging())
				AILogger.info(npcAI, "AttackManager: distanceToTarget " + PositionUtil.getDistance(npc, target, false));
			if (!isWithinChaseDistance(npc, target))
				return true;
		}
		double distanceToHome = npc.getDistanceToSpawnLocation();
		// if npc is far away from home
		int chaseHome = npc.isBoss() ? 150 : npc.getPosition().getWorldMapInstance().getTemplate().getAiInfo().getChaseHome();
		if (distanceToHome > chaseHome) {
			return true;
		}
		// start thinking about home after 100 meters and no attack for 10 seconds (only for default monsters)
		if (chaseHome <= 200) { // TODO: Check Client and use chase_user_by_trace value
			if ((npc.getGameStats().getLastAttackTimeDelta() > 20 && npc.getGameStats().getLastAttackedTimeDelta() > 20)
				|| (distanceToHome > chaseHome / 2 && npc.getGameStats().getLastAttackedTimeDelta() > 10)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * The distance from the NPC beyond which a fighting NPC gives its target up: 50 m for a boss, else the chase distance of the map.
	 */
	public static int maxChaseDistance(Npc npc) {
		return npc.isBoss() ? 50 : npc.getPosition().getWorldMapInstance().getTemplate().getAiInfo().getChaseTarget();
	}

	/**
	 * Whether the target is close enough that the NPC keeps it in a fight. The aggro check uses it too, so an NPC whose aggro range is larger than this
	 * distance does not start a fight that it would give up at once.
	 */
	public static boolean isWithinChaseDistance(Npc npc, VisibleObject target) {
		if (npc.getWorldId() != target.getWorldId() || npc.getInstanceId() != target.getInstanceId())
			return false;
		return isWithinChaseDistance(npc.getX(), npc.getY(), npc.getZ(), target.getX(), target.getY(), target.getZ(), maxChaseDistance(npc));
	}

	/** Center to center, like the give-up check always measured it. */
	static boolean isWithinChaseDistance(float npcX, float npcY, float npcZ, float targetX, float targetY, float targetZ, int maxChaseDistance) {
		return PositionUtil.isInRange(npcX, npcY, npcZ, targetX, targetY, targetZ, maxChaseDistance);
	}
}
