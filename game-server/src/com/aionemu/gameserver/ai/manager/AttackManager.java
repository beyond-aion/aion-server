package com.aionemu.gameserver.ai.manager;

import com.aionemu.gameserver.ai.*;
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

	private static final long FIGHT_START_PAUSE_MS = 100;

	public static void startAttacking(NpcAI npcAI) {
		npcAI.cancelCombatActions();
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, AiLogCategory.ATTACK, "AttackManager: startAttacking");
		}
		npcAI.getOwner().getGameStats().setFightStartingTime();
		VisibleObject target = npcAI.getOwner().getTarget();
		if (target instanceof Creature) // may be null at this point (-> triggering then TARGET_GIVEUP)
			EmoteManager.emoteStartAttacking(npcAI.getOwner(), (Creature) target);
		npcAI.getWorkQueue().schedule(NpcTimer.FIGHT_START_PAUSE, System.currentTimeMillis() + FIGHT_START_PAUSE_MS, npcAI::requestCombatAction);
		npcAI.startFightTick(); // once per fight: this runs only when the NPC enters FIGHT; a pending tick is kept
	}

	/**
	 * Executes the established manager behavior for a selected attack intention.
	 */
	public static void executeAttackIntention(NpcAI npcAI, AttackIntention attackIntention) {
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, AiLogCategory.ATTACK, "AttackManager: chooseAttack " + attackIntention);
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
			AILogger.info(npcAI, AiLogCategory.ATTACK, "AttackManager: attackTimeDelta " + npc.getGameStats().getLastAttackTimeDelta());
		}

		if (npcAI.getWorkQueue().isPending(NpcTimer.FIGHT_START_PAUSE))
			return; // the first chase waits for the pause; its timer requests the decision

		// The NPC stands still while the animation of its last skill plays: it neither chases nor switches its target then
		if (npc.getGameStats().getAnimationEnd() > System.currentTimeMillis()) {
			npc.getMoveController().abortMove();
			if (npcAI.isLogging())
				AILogger.info(npcAI, AiLogCategory.ATTACK, "AttackManager: no chase during skill animation");
			npcAI.requestCombatAction();
			return;
		}

		// switch target if there is more hated creature
		if (npc.getGameStats().getLastChangeTargetTimeDelta() > 5) {
			Creature mostHated = npc.getAggroList().getTarget(AggroTarget.MOST_HATED);
			if (mostHated != null && !mostHated.equals(npc.getChaseTarget())) {
				if (npcAI.isLogging()) {
					AILogger.info(npcAI, AiLogCategory.TARGET, "AttackManager: switching target during chase");
				}
				npcAI.onCreatureEvent(AIEventType.TARGET_CHANGED, mostHated);
				return;
			}
		}
		VisibleObject lostTarget = npc.getChaseTarget();
		if (lostTarget == null) {
			if (npcAI.pendingGiveUp() != null) {
				npcAI.requestCombatAction(); // the pending give-up runs in the decision or at the end of the running step
				return;
			}
			npcAI.giveUpInvalidTarget(); // no target left at all
			return;
		}
		if (lostTarget instanceof Creature lost && (lost.isDead() || !lost.isSpawned())) {
			npcAI.requestCombatAction(); // the decision switches to the most hated creature or gives up
			return;
		}
		if (!npc.canSee(lostTarget)) {
			// a creature that went into hide is given up at the end of the running step, or at once when no step runs; see runDeferredGiveUp
			if (lostTarget instanceof Creature hiddenCreature)
				npcAI.deferGiveUp(hiddenCreature, GiveUpReason.LOST_TARGET);
			else
				npcAI.giveUpInvalidTarget(); // a hidden creature that is not a creature cannot be attacked either
			return;
		}
		// the chase time is given up at the end of the running action, or now (see giveUpWhenIdle); the chase does not go on meanwhile
		if (ChaseTimeLimit.isExpired(npc)) {
			giveUpWhenIdle(npcAI);
			return;
		}
		if (checkGiveupDistance(npcAI)) {
			npcAI.giveUpTarget();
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
		// an immobile NPC cannot walk to its target: it stays in the fight, and the fight tick (see FightTick) checks the target again every period, so a
		// target that comes into reach is attacked. Only an sp NPC gives up here at once; any other NPC keeps the fight, its chase time is checked by the tick.
		if (usesDistanceRules(npc) || !npcAI.isInState(AIState.FIGHT))
			npcAI.giveUpTarget();
	}

	/**
	 * The flying-target decision at the end of a chase step, before the next step starts.
	 * A fighting NPC whose chase target flies and that the normal attack cannot get at (see {@link FleeFromTarget#canAttackGetAt}) starts its flight
	 * here, and its first flee step starts at once. Anything else returns false and the chase goes on as before. A target that does not fly costs nothing
	 * more than the state and flying checks.
	 *
	 * @return true if the chase step must end here without starting another step: the flight started now, or it began during this step (its first flee
	 * step is due at this step end, see {@link FleeFromTarget#wakeUpAt})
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

	/**
	 * The ranks by hate that {@link #otherReachableEnemy} looks at, the most hated first.
	 */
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
	 * Gives up the chase target that went out of sight, waiting for its give-up (see {@link NpcAI#deferGiveUp}). The hate of the target is removed,
	 * the walk is aborted with a deferred stop, and the next decision waits for the pause (see {@link TargetEventHandler#onHiddenTargetGiveup}). A target
	 * that came back into sight, or a fight that ended meanwhile, drops the pending give-up without any action, so the normal rules decide.
	 *
	 * @return true if the give-up ran
	 */
	private static boolean giveUpHiddenTarget(NpcAI npcAI, Creature hidden) {
		Npc npc = npcAI.getOwner();
		if (!npcAI.isInState(AIState.FIGHT) || !npc.isSpawned() || npc.isDead() || hidden.isDead() || !hidden.isSpawned() || npc.canSee(hidden)) {
			npcAI.clearPendingGiveUp();
			return false;
		}
		TargetEventHandler.onHiddenTargetGiveup(npcAI, hidden);
		return true;
	}

	/**
	 * Runs the pending give-up, if one waits (see {@link NpcAI#deferGiveUp}): the give-up of a hidden target at the end of its running step, or the give-up of a
	 * chase time that ran out during an action. Both are checked again here; a renewal or a fight that ended meanwhile drops the pending give-up without any action.
	 *
	 * @return true if the give-up ran, so the walk stops with it; false if nothing ran, or the give-up waits again for an animation or a step
	 */
	public static boolean runDeferredGiveUp(NpcAI npcAI) {
		DeferredGiveUp pending = npcAI.pendingGiveUp();
		if (pending == null)
			return false;
		return switch (pending.reason()) {
			case LOST_TARGET -> giveUpHiddenTarget(npcAI, pending.target());
			case CHASE_TIME -> giveUpChaseTimeAfterAction(npcAI);
		};
	}

	/**
	 * The give-up of a chase time that ran out during an action: given up now when nothing runs any more, otherwise it waits again. The fight must still go on
	 * (in FIGHT, or during a flight from a flying target, whose state lies on the fight) and the chase time must still be expired, so a renewal by attack,
	 * damage, hate or skill cancels the give-up.
	 *
	 * @return true if the target was given up now
	 */
	private static boolean giveUpChaseTimeAfterAction(NpcAI npcAI) {
		Npc npc = npcAI.getOwner();
		boolean fightGoesOn = npcAI.isInState(AIState.FIGHT) || npcAI.activeState() instanceof NpcFleeState;
		if (!fightGoesOn || !npc.isSpawned() || npc.isDead() || !ChaseTimeLimit.isExpired(npc)) {
			npcAI.clearPendingGiveUp();
			return false;
		}
		switch (GiveUpTiming.decide(true, actionRunning(npcAI, System.currentTimeMillis()), isStepRunning(npcAI))) {
			case GIVE_UP_NOW -> {
				npcAI.giveUpTarget(); // the give-up clears the pending give-up
				return true;
			}
			case WAIT_FOR_ANIMATION, WAIT_FOR_STEP -> npcAI.wakeAfterRunningAction();
			default -> npcAI.clearPendingGiveUp();
		}
		return false;
	}

	/**
	 * Gives up a chase time that ran out: at once when no movement step, attack animation, skill animation or cast runs; otherwise the give-up waits for their
	 * end (see {@link GiveUpTiming}). A give-up never cancels a cast and never stops a running step. Does nothing while the chase time has not run out.
	 *
	 * @return true if the chase time has run out and the give-up was handled, now or at the end of the running action; the caller must then not give up again
	 */
	public static boolean giveUpWhenIdle(NpcAI npcAI) {
		Npc npc = npcAI.getOwner();
		if (!ChaseTimeLimit.isExpired(npc))
			return false;
		GiveUpAction action = GiveUpTiming.decide(true, actionRunning(npcAI, System.currentTimeMillis()), isStepRunning(npcAI));
		if (npcAI.isLogging())
			AILogger.info(npcAI, AiLogCategory.TARGET, "AttackManager: chase time ran out, " + action);
		switch (action) {
			case GIVE_UP_NOW -> npcAI.giveUpTarget();
			case WAIT_FOR_ANIMATION, WAIT_FOR_STEP -> {
				Creature chaseTarget = npc.getChaseTarget() instanceof Creature creature ? creature : null;
				npcAI.deferGiveUp(chaseTarget, GiveUpReason.CHASE_TIME);
			}
			default -> {
			}
		}
		return true;
	}

	/**
	 * Whether an attack or skill animation, or a cast, still runs: the chase-time give-up waits for it.
	 */
	private static boolean actionRunning(NpcAI npcAI, long now) {
		Npc npc = npcAI.getOwner();
		return npc.getGameStats().getAnimationEnd() > now || npc.getGameStats().getAutoAttackAnimationEnd() > now || npcAI.isUsingSkill() || npc.isCasting();
	}

	/**
	 * Whether a movement step runs: the end of the running step is pending in the work queue of the NPC.
	 */
	private static boolean isStepRunning(NpcAI npcAI) {
		return npcAI.getWorkQueue().isPending(NpcTimer.STEP_END);
	}

	/**
	 * The give-up rules of a fighting NPC: the distance and home rules, only for sp NPCs (see
	 * {@link #usesDistanceRules}). A chase time that ran out is handled by {@link #giveUpWhenIdle}, which makes this return false, so the caller
	 * does not give up again. Also used while the NPC flees from a flying target.
	 */
	public static boolean checkGiveupDistance(NpcAI npcAI) {
		Npc npc = npcAI.getOwner();
		if (ChaseTimeLimit.isExpired(npc)) {
			giveUpWhenIdle(npcAI); // the give-up runs at the end of the running action or now; the caller must not give up again
			return false;
		}
		if (!usesDistanceRules(npc))
			return false;
		// if target run away too far
		VisibleObject target = npc.getChaseTarget();
		if (target != null) {
			if (npcAI.isLogging())
				AILogger.info(npcAI, AiLogCategory.ATTACK, "AttackManager: distanceToTarget " + PositionUtil.getDistance(npc, target, false));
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
	 * Whether the distance and home rules of the emulator apply to the fighting NPC: only for sp NPCs (template max_chase_time -1, whose area rule is not
	 * implemented). For every other NPC the chase time alone decides, like the original.
	 */
	public static boolean usesDistanceRules(Npc npc) {
		return npc.getObjectTemplate().isChaseAreaMode();
	}

	/**
	 * The distance from the NPC beyond which a fighting sp NPC gives its target up: 50 m for a boss, else the chase distance of the map. Only used when
	 * {@link #usesDistanceRules} is true.
	 */
	public static int maxChaseDistance(Npc npc) {
		return npc.isBoss() ? 50 : npc.getPosition().getWorldMapInstance().getTemplate().getAiInfo().getChaseTarget();
	}

	/**
	 * Whether the target is close enough that the NPC keeps it in a fight. Only an sp NPC has this distance limit; any other NPC keeps a target in the same
	 * world and instance. The aggro check uses it too, so an sp NPC whose aggro range is larger than this distance does not start a fight that it would give
	 * up at once.
	 */
	public static boolean isWithinChaseDistance(Npc npc, VisibleObject target) {
		if (npc.getWorldId() != target.getWorldId() || npc.getInstanceId() != target.getInstanceId())
			return false;
		if (!usesDistanceRules(npc))
			return true;
		return isWithinChaseDistance(npc.getX(), npc.getY(), npc.getZ(), target.getX(), target.getY(), target.getZ(), maxChaseDistance(npc));
	}

	/**
	 * Center to center, like the give-up check always measured it.
	 */
	static boolean isWithinChaseDistance(float npcX, float npcY, float npcZ, float targetX, float targetY, float targetZ, int maxChaseDistance) {
		return PositionUtil.isInRange(npcX, npcY, npcZ, targetX, targetY, targetZ, maxChaseDistance);
	}
}
