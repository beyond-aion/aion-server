package com.aionemu.gameserver.ai.state;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.FleeFromTarget;
import com.aionemu.gameserver.ai.FlyingTargetResponse;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.NpcTick;
import com.aionemu.gameserver.ai.NpcTimer;
import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.ai.handler.TargetEventHandler;
import com.aionemu.gameserver.ai.handler.ThinkEventHandler;
import com.aionemu.gameserver.ai.manager.AttackManager;
import com.aionemu.gameserver.ai.manager.ChaseTimeLimit;
import com.aionemu.gameserver.ai.manager.EmoteManager;
import com.aionemu.gameserver.configs.main.GeoDataConfig;
import com.aionemu.gameserver.configs.main.GeoDataConfig.Mode;
import com.aionemu.gameserver.controllers.movement.NpcNavigator;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * The NPC flees from a flying target that its normal attack cannot reach (see {@link FleeFromTarget}). The state lies on top of the fight
 * (temporary), so the fight below keeps its hate list and target until the give-up. It answers as {@link AIState#FLEE}: no attack starts a fight
 * during the flight, and sight does not aggro.
 *
 * <p>Timing (no random waiting): the flight starts with the message and its first step at the NPC's wake-up
 * ({@link FleeFromTarget#wakeUpAt}): the end of a running walk, else the pending attack delay if it ends before the tick, else the next AI tick.
 * A flight that begins at the end of a chase step ({@link AttackManager#flightAtChaseStepEnd}) starts its first step at once instead, at that step end.
 * Steps follow each other at once. The running clock is {@link FleeFromTarget#DURATION_MS}; held time does not count.
 *
 * <p>Held (a movement restraint such as a root or stun): the clock stops. If the NPC can attack and the target is in reach (the strict reach now, see
 * {@link FleeFromTarget#canReachNow}: a held NPC cannot walk up to a low target), it strikes: the flight is left, its remaining time is kept for
 * that target, and the fight below attacks as usual. Otherwise it waits. Released, it evaluates the target again ({@link FleeFromTarget#canAttackGetAt}
 * counts a low flight) and runs again at its next wake-up with the message, for the remaining time.
 *
 * <p>Early end, at once: the target is dead, gone, in another world or instance, or farther than {@link FleeFromTarget#MAX_DISTANCE}, or the
 * give-up distance rules of the fight apply. That is TARGET_GIVEUP through the existing give-up path. A chase time that ran out ends the flight at the end of
 * its running step, or now when nothing runs (see {@link AttackManager#giveUpWhenIdle}).
 *
 * <p>End by time: the fight is given up silently (the target's hate removed, attack slot and combat target released, shown target cleared). The NPC
 * stops and acts at its next wake-up: a random walker near home walks randomly, anything else goes home through the normal end of a fight. Until then it
 * ignores sight; an attack from a creature it reaches with its normal attack starts the fight against that creature. If another enemy in sight is hated
 * at that end, the fight goes on against it and the hate list stays.
 *
 * <p>Death, despawn and a new spawn cancel all timers; leaving the state cancels the flight's timers and stops its walk.
 *
 * <p>A skill use on top of the flight pauses nothing: the timers wait for its end and go on.
 */
public final class NpcFleeState extends NpcState {

	private final Creature target;
	private final NpcState below;
	/** Running time already used by the flight, in milliseconds. Only the work queue reads and writes it. */
	private long accumulatedMs;
	/** Start of the current running segment in epoch milliseconds, or -1 while held. */
	private long runningSince = -1;
	/** True after the flight, during the wait that follows the give-up. */
	private boolean waiting;
	/** The wait after the give-up ends in a random walk instead of the way home. */
	private boolean walkRandomlyAfter;
	/** The first flee step starts at once (the flight began at the end of a chase step), not at the next wake-up. */
	private final boolean firstStepAtOnce;

	/**
	 * @param accumulatedMs running time the flight has already used, zero for a new flight or the time kept when a held flight struck
	 * @param firstStepAtOnce the first flee step starts at once, see {@link FleeFromTarget#start}
	 */
	public NpcFleeState(Creature target, NpcState below, long accumulatedMs, boolean firstStepAtOnce) {
		this.target = target;
		this.below = below;
		this.accumulatedMs = accumulatedMs;
		this.firstStepAtOnce = firstStepAtOnce;
	}

	/** The state below, the fight that continues after the flight. */
	@Override
	public NpcState below() {
		return below;
	}

	@Override
	public AIState aiState() {
		return AIState.FLEE;
	}

	@Override
	public boolean isTemporary() {
		return true;
	}

	@Override
	public void onEnter(NpcAI ai) {
		if (FleeFromTarget.mayFlee(ai))
			resumeRunning(ai, firstStepAtOnce);
		armCheck(ai);
	}

	/** Leaving the flight: its timers do not run any more, and the walk of the flight stops. */
	@Override
	public void onExit(NpcAI ai) {
		ai.getWorkQueue().cancel(NpcTimer.FLEE_CHECK);
		ai.getWorkQueue().cancel(NpcTimer.FLEE_STEP);
		ai.getWorkQueue().cancel(NpcTimer.FLEE_PAUSE);
		if (ai.getOwner().isSpawned() && !ai.getOwner().isDead())
			ai.getOwner().getMoveController().abortMove();
	}

	/** A flee step is finished: the next one follows at once, without a pause. */
	@Override
	public void onTargetReached(NpcAI ai) {
		if (!waiting && runningSince >= 0)
			scheduleStepAt(ai, System.currentTimeMillis());
	}

	/** The chase is not wanted while fleeing: the target leaving the sight does nothing here. */
	@Override
	public void onTargetTooFar(NpcAI ai) {
	}

	/** Whether the NPC is at its flee point. */
	@Override
	public boolean isDestinationReached(NpcAI ai) {
		return ai.getOwner().getMoveController().isAtWalkPoint();
	}

	/**
	 * Called by the attack handler for an attack on the NPC. During the wait after the flight, an attacker that the NPC reaches with its normal attack
	 * starts the fight: the flight is left and the NPC is idle, so the normal attack handling starts the fight. In every other case the attack is
	 * ignored.
	 */
	public void answerAttackDuringWait(NpcAI ai, Creature attacker) {
		if (!waiting || ai.activeState() != this)
			return;
		if (!attacker.isSpawned() || attacker.isDead() || !FleeFromTarget.canReachNow(ai.getOwner(), attacker))
			return;
		ai.endFlightFromTarget();
		ai.setStateIfNot(AIState.IDLE);
	}

	/**
	 * Starts or restarts a run: the message, and the first step at the NPC's wake-up, or at once when the flight began at a chase step end. The message
	 * goes out at that moment too.
	 */
	private void resumeRunning(NpcAI ai, boolean atOnce) {
		long now = System.currentTimeMillis();
		runningSince = now;
		sendFleeMessage(ai);
		scheduleStepAt(ai, atOnce ? now : nextWakeUp(ai, now));
	}

	private void sendFleeMessage(NpcAI ai) {
		if (target instanceof Player player)
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_UI_COMBAT_NPC_FLEE(ai.getOwner().getObjectTemplate().getL10n()));
	}

	/**
	 * The NPC's next wake-up after an event: the end of its running walk, else its pending attack delay if that ends before the next AI tick, else the
	 * AI tick (see {@link FleeFromTarget#wakeUpAt}). The tick is derived from the spawn time, so no periodic timer is needed.
	 */
	private static long nextWakeUp(NpcAI ai, long now) {
		Npc owner = ai.getOwner();
		long sinceSpawn = owner.getMillisSinceSpawn();
		long spawnedAt = sinceSpawn < 0 ? now : now - sinceSpawn;
		long tick = FleeFromTarget.nextTickAt(now, spawnedAt, NpcTick.periodMs(owner.getObjectId()));
		long stepEnd = owner.getMoveController().isInMove() ? dueOf(ai, NpcTimer.STEP_END) : 0;
		long attackEnd = Math.max(dueOf(ai, NpcTimer.COMBAT_DECISION), dueOf(ai, NpcTimer.CHASE_AFTER_ATTACK));
		return FleeFromTarget.wakeUpAt(now, tick, stepEnd, attackEnd);
	}

	/** The due time of a pending timer, or 0 if it is not pending. */
	private static long dueOf(NpcAI ai, NpcTimer key) {
		return ai.getWorkQueue().isPending(key) ? ai.getWorkQueue().dueTime(key) : 0;
	}

	private void scheduleStepAt(NpcAI ai, long dueAt) {
		ai.getWorkQueue().schedule(NpcTimer.FLEE_STEP, dueAt, () -> nextStep(ai));
	}

	/** Whether a skill use lies on this flight: the flight goes on after it, so its timers wait for it. */
	private boolean isCoveredBySkillUse(NpcAI ai) {
		return ai.activeState() instanceof NpcUseSkillState skillUse && skillUse.below() == this;
	}

	private void armCheck(NpcAI ai) {
		ai.getWorkQueue().schedule(NpcTimer.FLEE_CHECK, System.currentTimeMillis() + FleeFromTarget.CHECK_PERIOD_MS, () -> onCheck(ai));
	}

	/** Check timer: the early end, then the hold or release, then the running time. */
	private void onCheck(NpcAI ai) {
		if (isCoveredBySkillUse(ai)) {
			armCheck(ai);
			return;
		}
		if (ai.activeState() != this || waiting)
			return;
		if (endsAtOnce(ai))
			return;
		long now = System.currentTimeMillis();
		if (!FleeFromTarget.mayFlee(ai)) {
			holdRunning(ai, now);
			if (FleeFromTarget.strikesWhileHeld(ai.getOwner().canAttack(), FleeFromTarget.canReachNow(ai.getOwner(), target))) {
				strikeWhileHeld(ai, now);
				return;
			}
		} else if (runningSince < 0) {
			if (reevaluateAfterHold(ai))
				return; // the flight is over: the fight decides, see reevaluateAfterHold
		} else if (FleeFromTarget.remainingFlightMs(accumulatedMs, runningSince, now) <= 0) {
			beginWait(ai);
			return;
		}
		armCheck(ai);
	}

	/**
	 * A held NPC that can attack its target in reach strikes it. The flight is left with its remaining time kept for the same target; the fight below
	 * then decides as usual, so the normal attack cadence and the hate list apply. While the target stays in reach the fight goes on; when the target is
	 * out of reach, the decision starts a new flight from the kept time, which runs its remaining time and sends the flee message again.
	 */
	private void strikeWhileHeld(NpcAI ai, long now) {
		ai.keepFleeTime(target, FleeFromTarget.remainingFlightMs(accumulatedMs, runningSince, now));
		ai.endFlightFromTarget();
		ai.requestCombatAction();
	}

	/**
	 * The hold has ended: the NPC evaluates the target again, as a normal combat decision does. A target that is no longer flying (it landed or only
	 * glides), or one the normal attack can get at (see {@link FleeFromTarget#canAttackGetAt}, which includes a low flight), ends the flight: the
	 * fight decides (chase or attack), and a kept flight time is forgotten. A target that still flies and is out of that starts the flight again from the
	 * same clock, at the NPC's next wake-up, with the flee message.
	 *
	 * @return true if the flight ended here
	 */
	private boolean reevaluateAfterHold(NpcAI ai) {
		boolean reachable = target.isInFlyingState() && FleeFromTarget.canAttackGetAt(ai.getOwner(), target);
		FlyingTargetResponse response = FleeFromTarget.holdEndResponse(target.isInFlyingState(), reachable);
		if (response == FlyingTargetResponse.FLEE) {
			resumeRunning(ai, false);
			return false;
		}
		ai.endFlightFromTarget();
		ai.forgetFleeTime();
		ai.requestCombatAction();
		return true;
	}

	/** The NPC is held: its running time so far is kept, the walk and the pending step stop. */
	private void holdRunning(NpcAI ai, long now) {
		if (runningSince < 0)
			return;
		accumulatedMs += now - runningSince;
		runningSince = -1;
		ai.getWorkQueue().cancel(NpcTimer.FLEE_STEP);
		ai.getOwner().getMoveController().abortMove();
	}

	/** Step timer: the early end, else the next flee point is chosen while the NPC runs. */
	private void nextStep(NpcAI ai) {
		if (isCoveredBySkillUse(ai)) {
			scheduleStepAt(ai, System.currentTimeMillis() + FleeFromTarget.CHECK_PERIOD_MS);
			return;
		}
		if (ai.activeState() != this || waiting || runningSince < 0)
			return;
		if (endsAtOnce(ai))
			return;
		if (!FleeFromTarget.mayFlee(ai)) {
			scheduleStepAt(ai, System.currentTimeMillis() + FleeFromTarget.CHECK_PERIOD_MS); // a short block must not end the steps; a long one is a hold, see onCheck
			return;
		}
		chooseStep(ai);
	}

	/**
	 * Applies the early end: the target is lost, or the give-up distance rules of the fight apply. The fight is given up at once through the existing
	 * TARGET_GIVEUP path. Returns true if the flight ended here.
	 *
	 * <p>A target that hides does not count as lost here: as on the original server, the flight runs its full time, see {@link FleeFromTarget#DURATION_MS}.
	 */
	private boolean endsAtOnce(NpcAI ai) {
		Npc owner = ai.getOwner();
		if (ChaseTimeLimit.isExpired(owner)) {
			// the chase time runs out at the end of the running action (see giveUpWhenIdle): the flight ends here only if the give-up ran now
			AttackManager.giveUpWhenIdle(ai);
			return ai.activeState() != this;
		}
		boolean gone = target.isDead() || !target.isSpawned();
		boolean sameWorld = owner.getWorldId() == target.getWorldId() && owner.getInstanceId() == target.getInstanceId();
		// the 100 m rule of the flight is a distance rule to the target: only sp NPCs apply it, the others keep the target by their chase time
		double distance = sameWorld && AttackManager.usesDistanceRules(owner) ? PositionUtil.getDistance(owner, target) : 0;
		if (AttackManager.checkGiveupDistance(ai) || FleeFromTarget.targetLost(gone, sameWorld, distance)) {
			if (gone || !sameWorld)
				ai.giveUpInvalidTarget();
			else
				ai.giveUpTarget();
			return true;
		}
		return false;
	}

	/**
	 * The flight is over by its time: the fight is given up silently, here, and the NPC stops. It acts at its next wake-up: a random walker near home
	 * walks randomly, anything else goes home.
	 */
	private void beginWait(NpcAI ai) {
		waiting = true;
		ai.getWorkQueue().cancel(NpcTimer.FLEE_CHECK);
		ai.getWorkQueue().cancel(NpcTimer.FLEE_STEP);
		Npc owner = ai.getOwner();
		owner.getMoveController().abortMove();
		owner.getAggroList().stopHating(target);
		ai.releaseAttackSlot();
		owner.setCombatTarget(null);
		// the shown target is cleared first: the end of the fight would send the "gives up the pursuit" message to a player target; a flight's give-up
		// does not show it, the other give-ups keep it
		owner.setTarget(null);
		boolean nearHome = owner.isRandomWalker()
			&& FleeFromTarget.isNearHome(owner.getDistanceToSpawnLocation(), owner.getSpawn().getRandomWalkRange());
		walkRandomlyAfter = FleeFromTarget.walksRandomlyAfterFlight(owner.isRandomWalker(), nearHome);
		ai.getWorkQueue().schedule(NpcTimer.FLEE_PAUSE, nextWakeUp(ai, System.currentTimeMillis()), () -> endWait(ai));
	}

	/**
	 * The wait is over: the flight is left. A random walk starts from idle; otherwise the normal end of a fight sends the NPC home (with the return's own
	 * start delay).
	 */
	private void endWait(NpcAI ai) {
		if (isCoveredBySkillUse(ai)) {
			ai.getWorkQueue().schedule(NpcTimer.FLEE_PAUSE, System.currentTimeMillis() + FleeFromTarget.CHECK_PERIOD_MS, () -> endWait(ai));
			return;
		}
		if (ai.activeState() != this)
			return;
		ai.endFlightFromTarget();
		// only the flying target was given up: another enemy in reach keeps the fight going, and the hate list is reset only when none is left
		Creature other = AttackManager.otherReachableEnemy(ai.getOwner(), target);
		if (other != null && ai.isInState(AIState.FIGHT)) {
			TargetEventHandler.switchToOtherEnemy(ai, other);
			return;
		}
		if (walkRandomlyAfter) {
			ThinkEventHandler.forgetFight(ai.getOwner());
			ai.onGeneralEvent(AIEventType.ATTACK_FINISH);
			ai.setStateIfNot(AIState.IDLE);
			EmoteManager.emoteStartIdling(ai.getOwner());
			ai.getOwner().getGameStats().updateSpeedIfChanged();
			ai.think();
		} else {
			ThinkEventHandler.finishCombatThink(ai);
		}
	}

	/**
	 * Chooses the next flee point: up to {@link FleeFromTarget#ATTEMPTS} headings with a widening random offset, each checked for ground and
	 * the navigation graph (like the random walk). If none is accepted, or navigation does not apply, the geo path of the last heading is used.
	 */
	private void chooseStep(NpcAI ai) {
		Npc owner = ai.getOwner();
		float baseAngle = PositionUtil.calculateAngleFrom(target, owner);
		float distance = NpcNavigator.stepLengthFor(owner.getGameStats().getMovementSpeedFloat());
		float angle = FleeFromTarget.fleeAngle(baseAngle, randomUnit(), 1);
		// a flier keeps the straight geo path, as the random walk does
		if (owner.getMoveController().navigationApplies() && !owner.isFlying()) {
			for (int attempt = 1; attempt <= FleeFromTarget.ATTEMPTS; attempt++) {
				angle = FleeFromTarget.fleeAngle(baseAngle, randomUnit(), attempt);
				float[] point = FleeFromTarget.pointAt(owner.getX(), owner.getY(), angle, distance);
				float[] goal = owner.getMoveController().navigationGoalOrNull(point[0], point[1]);
				if (goal != null) {
					walkTo(ai, goal[0], goal[1], goal[2]);
					return;
				}
			}
		}
		walkGeoPath(ai, owner, angle, distance);
	}

	/** The geo path of a heading: the closest collision along it, as the fear movement takes it; without geo the straight point. */
	private void walkGeoPath(NpcAI ai, Npc owner, float angle, float distance) {
		if (GeoDataConfig.MODE == Mode.ON && GeoDataConfig.GEO_NPC_MOVE) {
			Vector3f loc = GeoService.getInstance().findMovementCollision(owner, angle, distance);
			walkTo(ai, loc.x, loc.y, loc.z);
		} else {
			float[] point = FleeFromTarget.pointAt(owner.getX(), owner.getY(), angle, distance);
			walkTo(ai, point[0], point[1], owner.getZ());
		}
	}

	/**
	 * Starts the walk to a flee point. The walk takes over the chase of the fight when one runs (NpcMoveController.takeOverWithPoint: the chase step
	 * ends here). A refused walk is not left standing: the flee step is asked again at the next check.
	 */
	private void walkTo(NpcAI ai, float x, float y, float z) {
		if (!ai.getOwner().getMoveController().takeOverWithPoint(x, y, z))
			scheduleStepAt(ai, System.currentTimeMillis() + FleeFromTarget.CHECK_PERIOD_MS);
	}

	/** A random number from -1 (inclusive) to 1 (exclusive), for the heading only. */
	private static float randomUnit() {
		return Rnd.nextFloat(2f) - 1f;
	}
}
