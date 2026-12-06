package com.aionemu.gameserver.ai;

import com.aionemu.gameserver.ai.state.NpcFleeState;
import com.aionemu.gameserver.configs.main.GeoDataConfig;
import com.aionemu.gameserver.configs.main.GeoDataConfig.Mode;
import com.aionemu.gameserver.controllers.effect.EffectController;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.SummonedObject;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.skillengine.effect.AbnormalState;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * Flight of a fighting NPC from a target that its normal attack cannot reach. The decision, the timing and the
 * heading choice are plain functions, so they can be tested without a running server; the entry points {@link #responseFor} and {@link #start} read
 * the NPC. The lifecycle of the flight is in {@link NpcFleeState}.
 *
 * <p>The normal attack counts as able to get at a flying target when it reaches the target now, or when the target flies so low that the ground below it is
 * closer than the reach (see {@link #canAttackGetAt}). Only a target out of both starts a flight.
 *
 * <p>Only a target in the real flying state ({@link Creature#isInFlyingState()}) starts a flight; a gliding target does not. A flight lasts
 * {@link #DURATION_MS} of running time: held time (a movement restraint) does not count. Steps follow each other without a pause. There is no random
 * waiting: the NPC acts at its wake-up, see {@link #wakeUpAt}. Each flee step goes away from the target (heading: the direction from the target to
 * the NPC plus a random offset of up to {@link #HALF_ANGLE_DEGREES} degrees, widened by the same amount on each further attempt, {@link #ATTEMPTS}
 * attempts).
 */
public final class FleeFromTarget {

	/** Length of one flight in milliseconds of running time; held time is not counted. */
	public static final long DURATION_MS = 5000;
	/** Center to center distance in meters beyond which the fight is given up at once. */
	public static final float MAX_DISTANCE = 100f;
	/** Attempts to find a walkable flee point for one step, with the offset widened on each attempt. */
	public static final int ATTEMPTS = 5;
	/** The random heading offset of the first attempt is up to this many degrees either way; each later attempt widens it by this much again. */
	public static final float HALF_ANGLE_DEGREES = 18f;
	/** How often the state checks its end rules and the hold. */
	public static final long CHECK_PERIOD_MS = 500;
	/** The smallest reach in meters: the sum of both bound radii and the attack range is counted with at least this value. */
	public static final float MIN_REACH_METERS = 2f;
	/** The base of the AI tick period is 2000 ms; the offset of 0 to 200 ms per NPC is derived from the object id, see {@link #tickPeriodMs}. */
	public static final long TICK_BASE_MS = 2000;
	/** Number of offsets of the AI tick period: the offsets are the object id modulo this value. */
	public static final int TICK_OFFSETS = 201;
	/**
	 * A random walker counts as near home when it is within its random walk range plus this many meters of its spawn point. The random walk range is the
	 * area the walker walks in, so this margin is the only value of this server's choice.
	 */
	public static final float HOME_MARGIN_METERS = 20f;
	/** Meters beyond the reach that the ground search below a flying target goes down; a ground farther below never gives reach anyway. */
	public static final float GROUND_SEARCH_MARGIN_METERS = 5f;

	private FleeFromTarget() {
	}

	/**
	 * The pure decision. Only a ground NPC that is fighting a target in the real flying state, which its normal attack cannot reach, flees or waits;
	 * everything else chases as before.
	 *
	 * @param targetInFlyingState the target is in the real flying state (FLYING, not RESTING); a gliding target is not
	 * @param ownerFlying the NPC itself flies or glides
	 * @param exempt the NPC follows unreachable flyers by its template, or it is a summoned object
	 * @param reachable the NPC's normal attack can get at the target, see {@link #canAttackGetAt} (only asked for a flying target)
	 * @param mayFlee the NPC can move and is not restrained right now
	 */
	public static FlyingTargetResponse decide(boolean targetInFlyingState, boolean ownerFlying, boolean exempt, boolean reachable, boolean mayFlee) {
		if (!targetInFlyingState || ownerFlying || exempt || reachable)
			return FlyingTargetResponse.CHASE;
		return mayFlee ? FlyingTargetResponse.FLEE : FlyingTargetResponse.WAIT;
	}

	/**
	 * The heading of a flee step in degrees.
	 *
	 * @param baseAngleDegrees the direction from the target to the NPC, as {@link PositionUtil#calculateAngleFrom} gives it
	 * @param randomUnit a random number from -1 (inclusive) to 1 (exclusive)
	 * @param attempt the attempt number of this step, from 1
	 */
	public static float fleeAngle(float baseAngleDegrees, float randomUnit, int attempt) {
		return baseAngleDegrees + randomUnit * HALF_ANGLE_DEGREES * attempt;
	}

	/** The point at the given distance from (x, y) in the given direction in degrees, with the same axes as the geo collision search. */
	public static float[] pointAt(float x, float y, float angleDegrees, float distance) {
		double radians = Math.toRadians(angleDegrees);
		return new float[]{x + (float) (Math.cos(radians) * distance), y + (float) (Math.sin(radians) * distance)};
	}

	/**
	 * The period of the AI tick of an NPC in milliseconds: 2000 plus the object id modulo 201, so 2000 to 2200 ms.
	 */
	public static long tickPeriodMs(int objectId) {
		return TICK_BASE_MS + Math.floorMod(objectId, TICK_OFFSETS);
	}

	/**
	 * The first tick of an NPC at or after the given time: the ticks are the multiples of the period counted from the spawn time.
	 *
	 * @param now the current time in epoch milliseconds
	 * @param spawnedAt the spawn time in epoch milliseconds
	 * @param periodMs the tick period, see {@link #tickPeriodMs}
	 */
	public static long nextTickAt(long now, long spawnedAt, long periodMs) {
		long elapsed = now - spawnedAt;
		if (elapsed <= 0)
			return spawnedAt;
		long ticks = (elapsed + periodMs - 1) / periodMs;
		return spawnedAt + ticks * periodMs;
	}

	/**
	 * The wake-up of an NPC after an event: the end of its running step if it walks, otherwise its pending attack delay if that ends before the next
	 * tick, otherwise the next tick. A time of 0 means that nothing is pending. Nothing is in the past.
	 *
	 * @param now the current time in epoch milliseconds
	 * @param nextTick the next AI tick, see {@link #nextTickAt}
	 * @param stepEndAt the end of the running step, or 0 if the NPC does not walk
	 * @param attackDelayEndAt the end of the pending attack delay, or 0 if none is pending
	 */
	public static long wakeUpAt(long now, long nextTick, long stepEndAt, long attackDelayEndAt) {
		if (stepEndAt > 0)
			return Math.max(now, stepEndAt);
		if (attackDelayEndAt > 0 && attackDelayEndAt < nextTick)
			return Math.max(now, attackDelayEndAt);
		return Math.max(now, nextTick);
	}

	/**
	 * Whether a random walker is near home: its distance to its spawn point is at most its random walk range plus {@link #HOME_MARGIN_METERS}.
	 */
	public static boolean isNearHome(double distanceToSpawn, int randomWalkRange) {
		return distanceToSpawn <= randomWalkRange + HOME_MARGIN_METERS;
	}

	/** After the flight the NPC walks randomly only if it is a random walker that is near home; anything else goes home. */
	public static boolean walksRandomlyAfterFlight(boolean randomWalker, boolean nearHome) {
		return randomWalker && nearHome;
	}

	/**
	 * Running time left of the flight, in milliseconds: the current running segment, begun at {@code runningSince}, counts while it runs; a held flight
	 * (runningSince -1) keeps what it has.
	 */
	public static long remainingFlightMs(long accumulatedMs, long runningSince, long now) {
		return DURATION_MS - accumulatedMs - (runningSince < 0 ? 0 : now - runningSince);
	}

	/**
	 * The decision after a hold has ended, the same rule as a combat decision: a target that is no longer flying, or one the normal attack can get at (see
	 * {@link #canAttackGetAt}), gives CHASE (the fight goes on); a target that still flies and is out of that gives FLEE.
	 */
	public static FlyingTargetResponse holdEndResponse(boolean targetInFlyingState, boolean reachable) {
		return decide(targetInFlyingState, false, false, reachable, true);
	}

	/**
	 * Whether a held flight strikes its target: the NPC can attack (not stunned, asleep, casting or similar) and the target is in reach of its normal
	 * attack. Otherwise a held NPC only waits.
	 */
	public static boolean strikesWhileHeld(boolean canAttack, boolean reachable) {
		return canAttack && reachable;
	}

	/**
	 * The running time already used by a flight that starts now: zero for a new flight, or the time that was kept when a held flight struck and the
	 * flight resumes from the same target (-1 when none was kept).
	 */
	public static long startedMs(long keptRemainingMs) {
		return keptRemainingMs < 0 ? 0 : DURATION_MS - keptRemainingMs;
	}

	/**
	 * Whether the target is lost for good: dead or despawned, in another world or instance, or farther than {@link #MAX_DISTANCE}. The fight is given
	 * up at once then.
	 *
	 * @param targetGone the target is dead or not spawned
	 * @param sameWorld the target is in the same world and instance as the NPC
	 * @param distance center to center distance in meters
	 */
	public static boolean targetLost(boolean targetGone, boolean sameWorld, double distance) {
		return targetGone || !sameWorld || distance > MAX_DISTANCE;
	}

	/**
	 * The decision for a fighting NPC whose chase target is the given creature. Called where the NPC has found that the target is out of its attack
	 * range; the NPC must be in its fight state. The reach is asked only for a flying target: a target that does not fly is chased in any case.
	 */
	public static FlyingTargetResponse responseFor(NpcAI ai, Creature target) {
		Npc npc = ai.getOwner();
		boolean exempt = npc instanceof SummonedObject || npc.getObjectTemplate().followsUnreachableFlying();
		boolean reachable = target.isInFlyingState() && canAttackGetAt(npc, target);
		FlyingTargetResponse response = decide(target.isInFlyingState(), npc.isFlying(), exempt, reachable, mayFlee(ai));
		if (response == FlyingTargetResponse.CHASE)
			ai.forgetFleeTime(); // the fight goes on without a flight, so a kept flight time is no longer valid
		return response;
	}

	/**
	 * Whether the normal attack of the NPC can get at the target, the rule that decides flight from a flying target: it reaches the target now (see
	 * {@link #canReachNow}), or the target flies so low that the ground below it is closer than the reach (see {@link #reachByHeight}). The height does not
	 * depend on {@link Npc#canAttack()}, so a short cast does not decide. Without ground below the target only {@link #canReachNow} counts. Different
	 * worlds or instances never reach.
	 */
	public static boolean canAttackGetAt(Npc npc, Creature target) {
		if (canReachNow(npc, target))
			return true;
		if (npc.getWorldId() != target.getWorldId() || npc.getInstanceId() != target.getInstanceId())
			return false;
		float reach = reachMeters(npc, target, attackRangeOf(npc));
		return reachByHeight(heightAboveGround(target, reach + GROUND_SEARCH_MARGIN_METERS), reach);
	}

	/**
	 * The pure height rule: the target is within the reach of the normal attack when its height above the ground below it is smaller than the reach. No
	 * ground (NaN) gives false.
	 *
	 * @param heightAboveGround the target's height above the ground below it in meters, see {@link #heightAboveGround}
	 * @param reachMeters the reach, see {@link #reachMeters}
	 */
	public static boolean reachByHeight(float heightAboveGround, float reachMeters) {
		return !Float.isNaN(heightAboveGround) && heightAboveGround < reachMeters;
	}

	/**
	 * The height of the target above the ground below it, in meters: the target's height minus the surface found below it, searched down to
	 * {@code searchDepth} meters under the target. {@link Float#NaN} when no ground lies there, or the geo data is off.
	 */
	static float heightAboveGround(Creature target, float searchDepth) {
		if (GeoDataConfig.MODE != Mode.ON)
			return Float.NaN;
		float groundZ = GeoService.getInstance().getZ(target.getWorldId(), target.getX(), target.getY(), target.getZ(), target.getZ() - searchDepth,
			target.getInstanceId());
		return Float.isNaN(groundZ) ? Float.NaN : target.getZ() - groundZ;
	}

	/**
	 * Whether the normal attack of the NPC reaches the target now: the NPC can attack, and the target is within its attack range, counted center to
	 * center with both bound radii and at least {@link #MIN_REACH_METERS}. Skills do not count.
	 */
	public static boolean canReachNow(Npc npc, Creature target) {
		return npc.canAttack() && isInReach(npc, target, attackRangeOf(npc));
	}

	private static float attackRangeOf(Npc npc) {
		return npc.getGameStats().getAttackRange().getCurrent() / 1000f;
	}

	/**
	 * Whether an attack with the given range reaches the target: the center to center distance is below the range plus both bound radii, or below
	 * {@link #MIN_REACH_METERS}, see {@link PositionUtil#isInRange}. Different worlds or instances never reach.
	 */
	static boolean isInReach(Npc npc, Creature target, float range) {
		return PositionUtil.isInRange(npc, target, range, false) || PositionUtil.isInRange(npc, target, MIN_REACH_METERS, true);
	}

	/**
	 * The reach of an attack in meters: the sum of both bound radii and the attack range, counted with at least {@link #MIN_REACH_METERS}.
	 */
	private static float reachMeters(Npc npc, Creature target, float range) {
		return Math.max(MIN_REACH_METERS, PositionUtil.getBoundRadius(npc) + PositionUtil.getBoundRadius(target) + range);
	}

	/**
	 * Whether the NPC can move right now: alive, not sitting, not restrained by a root, stun, sleep or similar, not afraid or confused, not casting.
	 * A flight that cannot move is held, see {@link NpcFleeState}.
	 */
	public static boolean mayFlee(NpcAI ai) {
		Npc npc = ai.getOwner();
		EffectController effects = npc.getEffectController();
		return npc.isSpawned() && !npc.isDead() && !npc.isInState(CreatureState.RESTING) && npc.canPerformMove()
			&& !effects.isInAnyAbnormalState(AbnormalState.CANT_MOVE_STATE) && !effects.isInAnyAbnormalState(AbnormalState.CANT_ATTACK_STATE)
			&& !effects.isUnderFear() && !effects.isConfused() && ai.isMoveSupported() && !npc.isCasting() && !ai.isUsingSkill();
	}

	/**
	 * Whether the end of a chase step may run the flying-target decision: only a fighting NPC whose chase target is in the real flying state. A ground
	 * target never reaches the decision, so the check stays cheap for them, and a walk that is not a fight is never decided here.
	 */
	public static boolean chaseStepEndMayDecide(boolean fighting, boolean targetInFlyingState) {
		return fighting && targetInFlyingState;
	}

	/**
	 * Starts a flight from the given target. The flight lies on top of the fight, which keeps its hate list and its target. A walk that is running
	 * ends at its step end: the flight does not stop it, see {@link NpcFleeState}.
	 *
	 * @param firstStepAtOnce the first flee step starts at once (the end of a chase step), not at the NPC's next wake-up
	 */
	public static void start(NpcAI ai, Creature target, boolean firstStepAtOnce) {
		ai.pushState(new NpcFleeState(target, ai.activeState(), startedMs(ai.takeFleeTime(target)), firstStepAtOnce));
	}
}
