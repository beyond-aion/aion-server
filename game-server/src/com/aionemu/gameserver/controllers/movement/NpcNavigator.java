package com.aionemu.gameserver.controllers.movement;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntPredicate;

import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.geoEngine.navigation.BlockedNodes;
import com.aionemu.gameserver.geoEngine.navigation.BlockedSnapshot;
import com.aionemu.gameserver.geoEngine.navigation.debug.NavigationDebug;
import com.aionemu.gameserver.geoEngine.navigation.model.Graph;
import com.aionemu.gameserver.geoEngine.navigation.movement.*;
import com.aionemu.gameserver.geoEngine.navigation.search.*;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.model.templates.npc.AbyssNpcType;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * Navigation of one NPC on the live server, one instance per {@link NpcMoveController}. It holds the path state of the NPC and moves it on the
 * navigation graph, and it answers the world queries of its searches ({@link GroundProbe}, {@link EdgeObstacles}).
 *
 * <p>It has three levels. {@link #moveToTarget} finds
 * the point to walk to for a target object, {@link #moveToGoal} chooses the path to a point (the stored one or a new
 * search), and {@link #step} walks one step of that path. Each level calls the one below.
 *
 * <p>MoveToTarget: the NPC walks
 * towards a target object: the target position is predicted, the goal of a ground NPC is put on the ground, and the main call
 * {@link #moveToGoal} walks one step. When that call neither moves nor arrives, a ring search looks for a point around the
 * target. A point found this way is remembered, and the next call walks to it again.
 *
 * <p>Main call: {@link #moveToGoal} gets a null given path and the flags {@link #MAIN_CALL_FLAGS} (2). The flags
 * argument is FLAG_KEEP_LOOK (bit 2). The reuse argument (1) of the call has no parameter here, so it is dropped.
 *
 * <p>Return codes are those of {@link #moveToGoal}: 0 moved, 1 failed, 2 arrived, 4 cannot move, 5 search too slow. Code 0 is
 * also returned for "already in range".
 *
 * <p>Not implemented:
 * <ul>
 * <li>The free-flight block for a flier is in {@link FlightRoute}, called from {@link #moveToTarget}. A flier's path to a point is
 * the straight two-point path or nothing ({@link #flightPath}); no graph search runs for it. No log is written when no path is free.</li>
 * <li>The trace chase of a player. It is not run after a failed ring search.</li>
 * <li>The tile test of a player. It is not run.</li>
 * <li>The door object id source of the target, since the server has no door NPC test.</li>
 * <li>The log line "Failed to find path". It is not written.</li>
 * </ul>
 *
 * <p>Simplifications and open points:
 * <ul>
 * <li>The attack state of the NPC is only compared with the value 1; other values are not distinguished.</li>
 * <li>The door-NPC test checks the NPC type and the template field of the NPC.</li>
 * <li>The range of the first main call: the range2 passed in, after the ground correction, is used.</li>
 * <li>The cell handlers of the ground query: the output z is taken as the ground height. Cell types that are not covered here may give a
 * different height.</li>
 * <li>The candidate loop of the ring approach: the radius factor f goes from 1.0 down to 0.6 in steps of 0.1 while f &gt; 0.5, so five values are tried.</li>
 * <li>The per-axis tolerance of the position test in the stored path endpoint rule ("±1e-4 in 3D").</li>
 * <li>The prediction keeps the goal z at zp. The z correction of the goal and of the ring approach covers one query case only.</li>
 * </ul>
 *
 * <p>Points where the result is unusual:
 * <ul>
 * <li>Ring search with flag 0: the boundary is 4.0 minus a margin, and the candidate takes the ground z of the query, not the probe height.
 * The squared distance is then the xy distance plus the height difference to the ground, so the search can succeed with flag 0.</li>
 * <li>Ring candidates whose 2.0 ground query fails are skipped, although the node could be tested with the last computed point.
 * The same holds for a 0.3751 candidate outside the boundary.</li>
 * <li>When the ground query at the goal returns nothing, the goal and range2 stay unchanged.</li>
 * </ul>
 */
public final class NpcNavigator implements GroundProbe, EdgeObstacles {
	/**
	 * Height of the NPC's radius, used as the lift above the ground.
	 */
	static final float RADIUS_HEIGHT = 2.0f;
	/**
	 * Object id the search ignores when the goal is not a creature.
	 */
	static final int NO_IGNORE_ID = 0;
	/**
	 * A step is the distance the NPC walks in 0.667 s. The same constant is the factor of the target prediction in
	 * {@link #moveToTarget}.
	 */
	public static final float STEP_FACTOR = 0.667f;

	private static final CreatureBody[] NO_BODIES = new CreatureBody[0];
	/**
	 * Movement mask bit of a turn penalty (value 2).
	 */
	private static final int TURN_BIT = 0x02;
	/**
	 * Duration of a step of an NPC that does not move (speed 0 or less), in milliseconds (5000).
	 */
	private static final int NO_SPEED_STEP_MS = 5000;
	/**
	 * Shortest duration of a step in milliseconds (100).
	 */
	private static final int MIN_STEP_MS = 100;
	/**
	 * Time added to a step with a turn, in milliseconds (300).
	 */
	static final int TURN_PENALTY_MS = 300;
	/**
	 * A turn of more than this many heading steps (4, 12 degrees) takes the turn penalty.
	 */
	private static final int TURN_THRESHOLD_STEPS = 4;
	/**
	 * A flying NPC takes the turn penalty only if its height difference to the goal of the step is at most this (0.5).
	 */
	private static final float FLYING_TURN_MAX_Z_DIFFERENCE = 0.5f;

	private final NpcMoveController controller;
	private final Npc owner;
	private final Graph graph;
	private final BlockedNodes blockedNodes;
	private final WalkChecks walks;
	/**
	 * The world queries in use, created by {@link #groundProbe} and reused while the owner keeps its world and instance.
	 */
	private GeoGroundProbe ground;
	private int groundWorldId;
	private int groundInstanceId;

	private BlockedSnapshot blockedSnapshot;
	/**
	 * Creatures the search avoids, collected once per navigation step by {@link #collectCreatures}.
	 */
	private CreatureBody[] creatures = NO_BODIES;
	private float selfRadius;

	NpcNavigator(NpcMoveController controller, Npc owner, Graph graph) {
		this.controller = controller;
		this.owner = owner;
		this.graph = graph;
		this.blockedNodes = GeoService.getInstance().getBlockedNodes(owner.getWorldId());
		this.walks = new MovementCheck(this, owner);
	}

	/**
	 * The graph this instance searches. The controller creates a new instance when the NPC changes its world.
	 */
	Graph graph() {
		return graph;
	}

	/**
	 * Moves the NPC towards the goal for one tick.
	 *
	 * @param ignoreId the object id the search and the creature avoidance skip, see {@link #NO_IGNORE_ID}
	 * @param range2   the squared range the NPC counts as arrived within; 0 means: arrived only at the point
	 * @param flags    the flags of {@link #moveToGoal}; {@link #FLAG_WHOLE_STAGE} walks a whole straight stage per call
	 * @return the {@link NpcNavigator} code: {@link NpcNavigator#MOVED}, {@link NpcNavigator#ARRIVED}, {@link NpcNavigator#FAILED},
	 * {@link NpcNavigator#CANNOT_MOVE} or {@link NpcNavigator#NO_TRY_PATH_FIND}
	 */
	int moveToward(float[] goal, int ignoreId, float range2, int flags) {
		blockedSnapshot = blockedNodes == null ? null : blockedNodes.forInstance(owner.getInstanceId());
		creatures = collectCreatures(goal, ignoreId);
		return moveToGoal(goal, ignoreId, range2, flags);
	}

	/**
	 * Moves the NPC towards a creature target for one tick with the rules of {@link NpcNavigator}.
	 *
	 * @param target the creature; its position is the goal and its id the object the search ignores
	 * @param range2 the squared range the NPC counts as arrived within, see {@link #range2ToTarget}
	 * @return the code of {@link NpcNavigator}, with the same meaning as the codes of {@link #moveToward}
	 */
	int moveTowardTarget(Creature target, float range2) {
		blockedSnapshot = blockedNodes == null ? null : blockedNodes.forInstance(owner.getInstanceId());
		creatures = collectCreatures(positionOf(target), target.getObjectId());
		int code = moveToTarget(target, range2, 0);
		if (AILogger.isMoveLogging(owner)) {
			float[] current = position();
			float[] targetPosition = positionOf(target);
			AILogger.moveinfo(owner, "ring: code=" + code + " dirIndex=" + owner.getAttackDirIndex() + " attackers=" + target.getAttackSlots().count()
					+ " range=" + (float) Math.sqrt(range2) + " distToTarget=" + (float) Math.sqrt(sq3(current, targetPosition)) + " pos="
					+ Arrays.toString(current) + " target=" + targetPosition[0] + "," + targetPosition[1] + "," + targetPosition[2]);
		}
		return code;
	}

	/**
	 * Collects the players the search avoids for this step, with their positions taken now. Empty when the NPC does not avoid players (see
	 * {@link CreatureAvoidance#avoidsPlayers}).
	 *
	 * <p>Instead of scanning grid cells of 32 m around each node and taking the players of their object lists, the candidates here are the
	 * players in the NPC's known list, which holds only objects within the NPC's visibility range, and only those within the search
	 * sphere of the start or the goal. The sphere has radius sqrt(max(2500, 2*d^2)), d being the start-goal distance, capped at the
	 * visibility range. The exact distance test in {@link CreatureAvoidance#isBlockedBy} decides, so the candidate set only has to cover
	 * the nodes that can be blocked. The player with {@code ignoreId} is skipped.
	 *
	 * <p>NPCs are not collected, so the NPC rule is never reached.
	 */
	private CreatureBody[] collectCreatures(float[] goal, int ignoreId) {
		boolean combatRun = owner.isInState(CreatureState.WEAPON_EQUIPPED);
		if (!CreatureAvoidance.avoidsPlayers(combatRun, CreatureAvoidance.COLLIDABLE_WITH_PC)) {
			return NO_BODIES;
		}
		selfRadius = PositionUtil.getBoundRadius(owner);
		float[] start = position();
		float sphere = (float) Math.sqrt(Math.max(PathSearch.MIN_SPHERE_RADIUS_SQUARED, 2f * sq3(start, goal)));
		float reach = Math.min(sphere, owner.getVisibleDistance());
		float reachSquared = reach * reach;
		List<CreatureBody> bodies = new ArrayList<>();
		owner.getKnownList().forEachPlayer(player -> {
			if (player.getObjectId() == ignoreId || player.isDead() || player.isInAnyHide()) {
				return;
			}
			float x = player.getX(), y = player.getY(), z = player.getZ();
			if (sq3(start, x, y, z) <= reachSquared || sq3(goal, x, y, z) <= reachSquared) {
				bodies.add(new CreatureBody(x, y, z, PositionUtil.getBoundRadius(player)));
			}
		});
		return bodies.isEmpty() ? NO_BODIES : bodies.toArray(NO_BODIES);
	}

	/**
	 * Squared goal range for a creature target: the NPC radius, the target radius and the attack range added, then squared. The server
	 * adds the radii the same way in {@link PositionUtil#isInRange(VisibleObject, VisibleObject, float, boolean)} when centerToCenter is
	 * false, which {@link PositionUtil#isInAttackRange} uses: both bound radii are added to the range there. The sum is clamped at 0
	 * (range2 is not negative). Inputs in metres.
	 */
	static float range2ToTarget(float selfRadius, float targetRadius, float attackRange) {
		float range = Math.max(0f, selfRadius + targetRadius + attackRange);
		return range * range;
	}

	/**
	 * Step length in metres for a speed in metres per second: the speed times {@link #STEP_FACTOR}
	 * Zero for a stopped NPC.
	 */
	public static float stepLengthFor(float speedMetresPerSecond) {
		if (speedMetresPerSecond <= 0f) {
			return 0f;
		}
		return speedMetresPerSecond * STEP_FACTOR;
	}

	/**
	 * Footprint steps of the first search: 1 plus the side radius of the NPC in cells, cut down to whole steps. An NPC with a master (a summoned object of a
	 * creature) has no footprint and searches with 0 steps.
	 */
	static int firstFootprintSteps(Creature owner) {
		return owner.getMaster() != owner ? 0 : ((int) (1f + owner.getObjectTemplate().getBoundRadius().getSide()));
	}

	/**
	 * Whether a search that found no path with the footprint of {@link #firstFootprintSteps} is retried without a footprint. Only the node limit of the
	 * search (pop limit) and a node path too long for the path builder lead to the retry. The footprint only changes the edge costs and never cuts an edge,
	 * so no other failure can succeed with footprint 0.
	 */
	static boolean needsFootprintFallback(SearchStatus status) {
		return status == SearchStatus.POP_LIMIT || status == SearchStatus.CHAIN_TOO_LONG;
	}

	/**
	 * The points of a search, or null when the search found no path.
	 */
	private static float[][] pathOf(SearchResult route) {
		return route.points().length > 0 ? route.points() : null;
	}

	/**
	 * Whether the NPC is too slow for the shortest step (a strong slow, or no speed at all).
	 */
	static boolean isTooSlowToStep(float speedMetresPerSecond) {
		return stepLengthFor(speedMetresPerSecond) < MIN_STEP;
	}

	float[] position() {
		return controller.currentPosition();
	}

	/**
	 * The step length of the NPC, see {@link #stepLengthFor}.
	 */
	float stepLength() {
		return stepLengthFor(owner.getGameStats().getMovementSpeedFloat());
	}

	/**
	 * Applies one movement order as a new step (see {@link MoveStep}). The NPC is not placed on {@code newPosition} here. It walks from
	 * its current position on the line to {@code newPosition}, and the controller places it along that line until the step is due.
	 * The look point becomes {@code look}, except in the combat run (see below). The controller sends the movement packet when its step state is complete.
	 *
	 * <p>The guards (alive, not in a cutscene, look not equal to the position) are applied here. The cutscene guard
	 * is missing, because this server has no cutscene state for NPCs. The order flags are not used here; the NPC motion controller handles them.
	 *
	 * <p>The duration is that of the start packet: the distance divided by the movement speed,
	 * at least 100 ms, and 5000 ms for an NPC that does not move. While the NPC has its weapon drawn (the state that selects the combat run) its
	 * turns cost nothing; otherwise a turn of more than 4 heading steps adds 300 ms and sets the turn bit of the mask. A flying NPC takes the penalty
	 * only within 0.5 m of height difference. Cutscenes, an extra speed, arc moves, other flags and a rotation period of the
	 * template. The server has none of them, so they are left out.
	 *
	 * <p>In the combat run (weapon drawn) the end of the step is sent as the goal, so the client stops at the
	 * step end instead of running on towards the far look point; outside the combat run the look point is sent.
	 */
	void order(float[] look, float[] newPosition, int heading, int flags) {
		float[] current = position();
		// No order when the look point is the NPC's current position (not the new one).
		if (owner.isDead() || sameSpot(look, current)) {
			return;
		}
		float speed = owner.getGameStats().getMovementSpeedFloat();
		int durationMs;
		boolean turn = false;
		if (speed <= 0f) {
			durationMs = NO_SPEED_STEP_MS;
		} else {
			durationMs = Math.max(MIN_STEP_MS, (int) ((float) Math.sqrt(sq3(current, newPosition)) * 1000f / speed));
			turn = turnTakesPenalty(owner, current, newPosition, heading);
		}
		float[] sentLook = controller.sendsStepEndAsGoal() ? newPosition : look;
		controller.beginStep(new MoveStep(current, newPosition, sentLook, (byte) heading, controller.stepMask(turn), startMsFor(turn), durationMs, speed));
	}

	/**
	 * Start time of a step: the step starts after the turn penalty when it turns, so the NPC stands still for those 300 ms and its arrival is
	 * shifted by the same time (the turn penalty is added to the duration).
	 */
	static long startMsFor(boolean turn) {
		return System.currentTimeMillis() + (turn ? TURN_PENALTY_MS : 0);
	}

	/**
	 * Movement mask of a start packet: the plain start mask, with the turn bit added when the step turns first.
	 */
	static byte startMask(boolean turn) {
		return turn ? MovementMask.NPC_TURN_MOVE_TO_GOAL : MovementMask.NPC_MOVE_TO_GOAL;
	}

	/**
	 * Whether a step from the NPC's current heading to {@code newHeading} turns first and takes the turn penalty. The
	 * combat run (weapon drawn) never turns first. A flying NPC takes the penalty only within 0.5 m of height difference. The turn is more than
	 * 4 heading steps, measured the short way round the full turn.
	 */
	static boolean turnTakesPenalty(Npc owner, float[] current, float[] newPosition, int newHeading) {
		if (owner.isInState(CreatureState.WEAPON_EQUIPPED)) {
			return false;
		}
		if (owner.isFlying() && Math.abs(current[2] - newPosition[2]) > FLYING_TURN_MAX_Z_DIFFERENCE) {
			return false;
		}
		return PositionUtil.getHeadingStepDifference(Byte.toUnsignedInt(owner.getHeading()), newHeading) > TURN_THRESHOLD_STEPS;
	}

	/**
	 * The arc of a random walk stage, or null when the stage is straight. The arc is walked when the goal lies more than 4 heading steps (12 degrees)
	 * away from the heading the clients have, measured the short way round. The arc starts with that heading as tangent, see {@link ArcPath}.
	 */
	static ArcPath randomWalkArcOrNull(Npc owner, float[] start, float[] goal, int goalHeading) {
		int facing = Byte.toUnsignedInt(owner.getHeading());
		if (PositionUtil.getHeadingStepDifference(facing, goalHeading) <= TURN_THRESHOLD_STEPS) {
			return null;
		}
		return ArcPath.planOrNull(start, facing, goal);
	}

	/**
	 * Nearest hit of a ray on the server's geo data, for the walk step and the walk check.
	 *
	 * <p>The approximations of the ray and ground queries are listed at {@link GeoGroundProbe}.
	 */
	@Override
	public float[] nearestHit(float[] from, float[] to, int ignoreId, float minLength) {
		return groundProbe().nearestHit(from, to, ignoreId, minLength);
	}

	/**
	 * Ground point on the server's geo data, see {@link #nearestHit} for what is still an approximation.
	 */
	@Override
	public float[] groundAt(float x, float y, float checkZ) {
		return groundProbe().groundAt(x, y, checkZ);
	}

	/**
	 * Blocked nodes come from the baked cache of the NPC's world, for the despawnable objects that are active in the NPC's instance.
	 * Closed doors are baked blocked nodes: a closed door is an active door-state node of the cache. A closed door would cost 2000 to cross, which closes the node; here the node is blocked instead. Deliberate deviation: a blocked node is never
	 * entered, also not as the goal.
	 */
	@Override
	public boolean blocked(int node) {
		return blockedSnapshot != null && blockedSnapshot.isBlocked(node);
	}

	@Override
	public boolean creatureAt(float[] point) {
		return CreatureAvoidance.isBlockedBy(point, selfRadius, creatures);
	}

	/**
	 * The world queries of the NPC's current world and instance. One probe is kept and reused while the owner stays in the same world and
	 * instance; a new one is made when either id differs.
	 */
	private GeoGroundProbe groundProbe() {
		int worldId = owner.getWorldId();
		int instanceId = owner.getInstanceId();
		if (ground == null || worldId != groundWorldId || instanceId != groundInstanceId) {
			ground = new GeoGroundProbe(GeoService.getInstance(), worldId, instanceId, null);
			groundWorldId = worldId;
			groundInstanceId = instanceId;
		}
		return ground;
	}

	private static float[] positionOf(Creature creature) {
		return new float[]{creature.getX(), creature.getY(), creature.getZ()};
	}

	/**
	 * Height of a creature for the free-flight block: the upper value of its bound radius.
	 */
	static float heightOf(Creature creature) {
		return creature.getObjectTemplate().getBoundRadius().getUpper();
	}

	/**
	 * Target height T of the free-flight block: the height of a player, else {@link FlightRoute#DEFAULT_TARGET_HEIGHT}.
	 */
	static float flightTargetHeight(Creature target) {
		return target instanceof Player ? heightOf(target) : FlightRoute.DEFAULT_TARGET_HEIGHT;
	}

	/**
	 * Target height of the sight function (before its minimum of 2.0): the target's bound radius upper value, for a creature of any
	 * kind, halved for a door NPC (type 2 with template abyssNpcType 3). Not the T of the free-flight block, see {@link #flightTargetHeight}.
	 */
	static float sightTargetHeight(Creature target) {
		float height = heightOf(target);
		return target instanceof Npc npc && npc.getAbyssNpcType() == AbyssNpcType.DOOR ? height * 0.5f : height;
	}

	/**
	 * The offset a moving target covers in {@link #STEP_FACTOR} seconds, see {@link PlayerMoveController#getPredictedOffset}. The offset is cut at a
	 * click target. An NPC target gives 0, so the prediction is then the target position.
	 */
	private static float[] predictedOffsetOf(Creature creature) {
		return creature instanceof Player player ? player.getMoveController().getPredictedOffset(STEP_FACTOR) : new float[3];
	}

	/**
	 * The meeting time of a moving target and the NPC: the smallest time t &gt;= 0 at which the NPC, walking at full speed straight towards the target,
	 * is within range of the target. In the horizontal plane let r be the target minus the NPC, v the target velocity, s the NPC speed and R the
	 * range (centre distance). The meeting is the smallest t &gt;= 0 with |r + v t| &lt;= s t + R. The roots of
	 * (v.v - s^2) t^2 + 2 (r.v - s R) t + (r.r - R^2) = 0 give it: with a = v.v - s^2, b = 2 (r.v - s R), c = r.r - R^2 (c &gt; 0 when the target is out of range),
	 * the smallest root is the meeting if a &gt; 0 (the inequality holds between the roots), the larger root if a &lt; 0 (it holds from there on), and
	 * -c / b if a is 0.
	 *
	 * <p>Deliberate deviation: the target is predicted {@link #STEP_FACTOR} seconds ahead whatever its path
	 * does. A player that runs towards the NPC is then predicted past it, so the NPC walks a full step through the meeting point and turns around.
	 * {@link #moveToTarget} uses this time instead: when it lies within one step, the prediction is the NPC's point of that time (see
	 * {@link #meetingOffset}), so the step ends there.
	 *
	 * @param npc      the NPC position {x, y, z}
	 * @param target   the target position {x, y, z}
	 * @param velocity the target velocity per second {x, y, z}; only x and y are used
	 * @param speed    the NPC speed in metres per second
	 * @param range    the range the NPC counts as arrived within, the centre distance in metres
	 * @return 0 when the target is already in range, the meeting time in seconds, or -1 when there is no meeting: the target stands still, the
	 * NPC does not move, or the target never comes within reach
	 */
	static float meetingTime(float[] npc, float[] target, float[] velocity, float speed, float range) {
		double rx = target[0] - npc[0];
		double ry = target[1] - npc[1];
		double rr = rx * rx + ry * ry;
		double range2 = (double) range * range;
		if (rr <= range2) {
			return 0f;
		}
		double vx = velocity[0];
		double vy = velocity[1];
		double vv = vx * vx + vy * vy;
		if (speed <= 0f || vv == 0.0) {
			return -1f;
		}
		double s = speed;
		double a = vv - s * s;
		double b = 2.0 * (rx * vx + ry * vy - s * range);
		double c = rr - range2;
		if (Math.abs(a) < MEETING_LINEAR_EPSILON) {
			if (b >= 0.0) {
				return -1f;
			}
			return (float) (-c / b);
		}
		double disc = b * b - 4.0 * a * c;
		if (disc < 0.0) {
			return -1f;
		}
		double root = Math.sqrt(disc);
		double first = (-b - root) / (2.0 * a);
		double second = (-b + root) / (2.0 * a);
		double lower = Math.min(first, second);
		double higher = Math.max(first, second);
		if (a > 0.0) {
			return lower >= 0.0 ? (float) lower : -1f;
		}
		return (float) higher;
	}

	/**
	 * The predicted offset of a target that meets the NPC at {@code time} (see {@link #meetingTime}). Its horizontal part leads to the point the NPC
	 * reaches at that time: the NPC walks {@code speed * time} metres straight towards the target's position at that time, so the NPC ends
	 * {@code range} metres from the target there. The z part is the target's height change over the time. The offset is taken from the target's
	 * current position, as {@link #predictedOffsetOf} is. If the NPC already stands on the predicted point, there is no direction to walk in, and the
	 * offset is the target's own movement over the time.
	 *
	 * @return the offset {x, y, z}
	 */
	static float[] meetingOffset(float[] npc, float[] target, float[] velocity, float speed, float time) {
		float px = target[0] + velocity[0] * time - npc[0];
		float py = target[1] + velocity[1] * time - npc[1];
		float length = (float) Math.sqrt(px * px + py * py);
		if (length <= 0f)
			return new float[]{velocity[0] * time, velocity[1] * time, velocity[2] * time};
		float along = speed * time / length;
		return new float[]{npc[0] + px * along - target[0], npc[1] + py * along - target[1], velocity[2] * time};
	}

	/**
	 * Whether the moving target flies or jumps. Such a target has no navigation node under it for the walk check of {@link #predictedGoal}.
	 */
	static boolean isAirborne(Creature creature) {
		return creature.isFlying() || creature instanceof Player player && player.getMoveController().isJumping();
	}

	/**
	 * The goal of a moving target (with the target check): the predicted ground point when the target can walk straight to it, else a copy of
	 * the target position.
	 *
	 * <p>Deliberate deviation: the check asks only whether the NPC can walk to the predicted point, so a player running
	 * against a thin wall led the NPC around the wall. Here the target must also reach the point:
	 * <ul>
	 * <li>A target on a navigation node that is neither jumping nor flying must pass the link walk over the graph. Only blocked nodes obstruct
	 * it; creatures do not.</li>
	 * <li>Every target, also an airborne or off-graph one, must pass a ray at body height ({@link #TARGET_BODY_HEIGHT}) with the ray of the
	 * movement check ({@link MovementCheck#RAY_MIN_LENGTH}).</li>
	 * </ul>
	 *
	 * @param blocked  the blocked nodes of the target walk, see {@link BlockedNodesOnly}
	 * @param airborne whether the target flies or jumps, see {@link #isAirborne}
	 * @param onGround the ground point under the predicted offset: x, y and the ground z
	 * @param zp       the lifted height of the goal
	 * @return {@code {onGround x, onGround y, zp}}, or a copy of {@code target}
	 */
	static float[] predictedGoal(GroundProbe probe, Graph graph, IntPredicate blocked, boolean airborne, float[] target, float[] onGround, float zp) {
		if (!targetReaches(probe, graph, blocked, airborne, target, onGround)) {
			return target.clone();
		}
		return new float[]{onGround[0], onGround[1], zp};
	}

	private static boolean targetReaches(GroundProbe probe, Graph graph, IntPredicate blocked, boolean airborne, float[] target, float[] onGround) {
		if (!airborne && graph != null && graph.nodeAt(target) >= 0
				&& !LinkWalk.isWalkable(graph, new BlockedNodesOnly(blocked), target, onGround)) {
			return false;
		}
		float[] from = {target[0], target[1], target[2] + TARGET_BODY_HEIGHT};
		float[] to = {onGround[0], onGround[1], onGround[2] + TARGET_BODY_HEIGHT};
		return probe.nearestHit(from, to, NO_IGNORE_ID, MovementCheck.RAY_MIN_LENGTH) == null;
	}


	/**
	 * Flags of the main call: MoveToGoal's FLAG_KEEP_LOOK (constant 2).
	 */
	static final int MAIN_CALL_FLAGS = NpcNavigator.FLAG_KEEP_LOOK;
	/**
	 * Height above the predicted target z (1.5).
	 */
	static final float PREDICT_LIFT = 1.5f;
	/**
	 * Height of the target's body above its position and above the ground under the predicted point, for the target ray of {@link #predictedGoal}.
	 * A 1.0 m body height is the value used here.
	 */
	static final float TARGET_BODY_HEIGHT = 1.0f;
	/**
	 * Largest |v.v - s^2| that counts as zero in {@link #meetingTime}, where the quadratic becomes linear.
	 */
	private static final double MEETING_LINEAR_EPSILON = 1e-9;
	/**
	 * Squared 2D distance up to which the prediction is the target itself (0.001).
	 */
	static final float PREDICT_SAME_SQ = 0.001f;
	/**
	 * A squared direction length counts as nonzero when its absolute value reaches this (1e-4).
	 */
	static final float DIRECTION_NONZERO_TOLERANCE = 1e-4f;
	/**
	 * Height of the ground query above the goal (2.0). The goal takes the z of the query output.
	 */
	static final float GROUND_LIFT = 2.0f;
	/**
	 * Constant of the ring permission's radius test (3.0).
	 */
	static final float RING_CLEARANCE = 3.0f;
	/**
	 * Smallest range2 for the ring search (1.0).
	 */
	static final float RING_MIN_RANGE2 = 1.0f;
	/**
	 * Ring radius factor (0.75).
	 */
	static final float RING_SCALE = 0.75f;
	/**
	 * Ring radius factor of the second try (0.3751).
	 */
	static final float RING_SECOND_SCALE = 0.3751f;
	/**
	 * Largest ring radius, and the lowest ring height (2.0).
	 */
	static final float RING_MAX_RADIUS = 2.0f;
	/**
	 * Boundary of the ring search when flag is 0 (4.0).
	 */
	static final float RING_BOUNDARY = 4.0f;
	/**
	 * Margin share of the boundary (0.02).
	 */
	static final float RING_MARGIN_SHARE = 0.02f;
	/**
	 * Smallest margin of the boundary (0.21).
	 */
	static final float RING_MARGIN_MIN = 0.21f;
	/**
	 * Height of the ring approach ground query above the goal (2.0; the probe height is the goal z + 2.0).
	 */
	static final float RING_APPROACH_LIFT = 2.0f;
	/**
	 * Radius factors of the ring approach candidates (1.0, then 0.1 less while f &gt; 0.5, so 1.0 to 0.6).
	 */
	private static final float[] RING_APPROACH_FACTORS = {1.0f, 0.9f, 0.8f, 0.7f, 0.6f};
	/**
	 * Height added to the target height difference for the ring candidates (1.0).
	 */
	static final float RING_HEIGHT_ADD = 1.0f;
	/**
	 * Time limit of the ring search in milliseconds (300).
	 */
	static final long RING_TIME_LIMIT_MS = 300L;
	/**
	 * Number of ring candidates (k = 0..11).
	 */
	static final int RING_STEPS = 12;
	/**
	 * Step between two ring candidates in direction indices: 10 steps, 30 degrees (10 * k).
	 */
	static final int RING_STEP_DIRS = 10;

	/**
	 * Direction cosines per heading, computed once when the class loads.
	 */
	private static final float[] COS = new float[PositionUtil.HEADING_STEPS_PER_TURN];
	/**
	 * Direction sines per heading, computed once when the class loads.
	 */
	private static final float[] SIN = new float[PositionUtil.HEADING_STEPS_PER_TURN];

	static {
		for (int i = 0; i < PositionUtil.HEADING_STEPS_PER_TURN; i++) {
			double angle = Math.toRadians(3.0 * i);
			COS[i] = (float) Math.cos(angle);
			SIN[i] = (float) Math.sin(angle);
		}
	}

	/**
	 * Id of the remembered target.
	 */
	private int rememberedTargetId;
	/**
	 * Target position when the point was remembered.
	 */
	private final float[] rememberedTarget = new float[3];
	/**
	 * Remembered approach point.
	 */
	private final float[] rememberedPoint = new float[3];
	/**
	 * Failure time in milliseconds, 0 when none.
	 */
	private long failTimeMs;
	/**
	 * Goal of the last failure: a search to a goal within {@link #LAST_FAIL_RANGE2} of it is not run again. It is cleared to {@link #noFailGoal()} at construction, on teleport and after a found path, so a fresh NPC has no failed goal.
	 */
	private float[] lastFailGoal = noFailGoal();
	/**
	 * The blocked-node snapshot of the last failure. A changed snapshot (a door opened or closed) makes the failed goal worth a new search.
	 */
	private BlockedSnapshot lastFailSnapshot;
	/**
	 * The path of the NPC between two calls, null when there is none.
	 */
	private StoredPath storedPath;
	/**
	 * Stage of the walk step: 0, 1 or 2.
	 */
	private int stage;
	/**
	 * Look point of the last walk step, written by {@link #step} through {@link #stepResult}.
	 */
	private final float[] stepLook = new float[3];
	/**
	 * New position of the last walk step, written by {@link #step} through {@link #stepResult}.
	 */
	private final float[] stepPosition = new float[3];
	/**
	 * Planned end position of the step to the waypoint, kept while the stage is {@link #STAGE_ADVANCE}. The next walk moves the index on only when the NPC
	 * stands here; a step that was cut short leaves the NPC short of the waypoint, so the walk goes to that waypoint again.
	 */
	private final float[] advanceEnd = new float[3];

	/**
	 * The "no failed goal" value: all NaN, so no comparison with it holds and no search is skipped because of it.
	 */
	private static float[] noFailGoal() {
		return new float[]{Float.NaN, Float.NaN, Float.NaN};
	}

	/**
	 * Resets the state to that of a fresh NPC (on creation and on teleport).
	 */
	void reset() {
		storedPath = null;
		lastFailGoal = noFailGoal();
		lastFailSnapshot = null;
		stage = 0;
		failTimeMs = 0;
		rememberedTargetId = 0;
	}

	/**
	 * Whether the walk to the target has been failing for longer than the given time. The failure time is set by the first failed
	 * {@link #moveToTarget} and cleared by the next one that moves.
	 */
	boolean failingLongerThan(long milliseconds) {
		return failTimeMs != 0 && System.currentTimeMillis() > failTimeMs + milliseconds;
	}

	/**
	 * Moves the NPC towards the target for one tick (the whole routine).
	 *
	 * <p>The range2 of the first main call is the range2 passed in, after the ground correction.
	 *
	 * @param target the target object
	 * @param range2 squared range; changed by the ground correction
	 * @param flag   caller flag: 0 for the normal call. A non-zero flag disables the "already in range" return and makes the
	 *               ring boundary range2
	 * @return the return code of {@link #moveToGoal}, or {@link #FAILED} when the target is in another world or no-move-around
	 * is set
	 */
	public int moveToTarget(Creature target, float range2, int flag) {
		if (!owner.isInWorld() || !target.isInWorld() || owner.getWorldId() != target.getWorldId()) {
			return FAILED;
		}
		float[] tp = positionOf(target);
		// The remembered point is used while the target has not moved and the NPC is still out of range of it.
		boolean remembered = false;
		if (target.getObjectId() == rememberedTargetId && sameSpot(tp, rememberedTarget)) {
			remembered = range2 > sq3(tp, rememberedPoint);
		}

		final float rangeToTarget2 = range2;
		float[] npcStart = position();
		// Predicted target point, moved onto the ground when possible. Deliberate deviation (see meetingTime): when the target meets the NPC
		// within one step, the offset ends at the NPC's point of that meeting, so the step is shorter than a full one and ends there.
		float[] offset = predictedOffsetOf(target);
		float[] velocity = {offset[0] / STEP_FACTOR, offset[1] / STEP_FACTOR, offset[2] / STEP_FACTOR};
		float meeting = meetingTime(npcStart, tp, velocity, owner.getGameStats().getMovementSpeedFloat(), (float) Math.sqrt(range2));
		if (meeting > 0f && meeting < STEP_FACTOR) {
			offset = meetingOffset(npcStart, tp, velocity, owner.getGameStats().getMovementSpeedFloat(), meeting);
		}
		float predX = tp[0] + offset[0];
		float predY = tp[1] + offset[1];
		float predZ = tp[2] + offset[2];
		float zp = Math.max(predZ, tp[2]) + PREDICT_LIFT;
		float dx = predX - tp[0];
		float dy = predY - tp[1];
		float[] goal;
		if (dx * dx + dy * dy <= PREDICT_SAME_SQ) {
			goal = tp.clone();
		} else {
			float[] onGround = groundAt(predX, predY, zp);
			if (onGround == null || !walks.directWalk(npcStart, new float[]{onGround[0], onGround[1], zp})) {
				// No ground, or the movement check blocks the walk to the ground point (its result 1).
				goal = tp.clone();
			} else {
				// Deliberate deviation: the target itself must also walk to the point (see predictedGoal).
				goal = predictedGoal(this, graph, this::blocked, isAirborne(target), tp, onGround, zp);
			}
		}

		// Ring permission, and "already in range" for flag 0 when no point is remembered.
		boolean ringAllowed = ringPermitted(target, range2, flag);
		if (!remembered && flag == 0 && sq3(tp, npcStart) <= range2 && !(ringAllowed && hasPathToMove())) {
			return MOVED;
		}

		// Ground NPC. The goal takes the xyz of the query (z is the ground height found, not the query height), and range2 is corrected.
		if (!owner.isFlying()) {
			float zOld = goal[2];
			float[] onGround = groundAt(goal[0], goal[1], zOld + GROUND_LIFT);
			if (onGround != null) {
				goal = new float[]{onGround[0], onGround[1], onGround[2]};
				range2 = rangeAroundGoal(range2, goal, tp);
			}
		}

		// Ring approach, when the ring permission holds without the path term, range2 is positive and no point is remembered. The
		// stored path endpoint rule comes first: when it applies, the goal is the endpoint and no candidate is looked for.
		// A candidate that is found sets flag to 1 for the ring search.
		int searchFlag = flag;
		if (owner.isFlying()) {
			// The free-flight block of a flying NPC. The stored path rule comes first (its side effect sets the goal to the path end). The
			// block always ends in the main call, so the ring approach below is not reached for a flier.
			float[] endpoint = storedPathEndpoint(goal, npcStart);
			if (endpoint != null) {
				goal = endpoint;
			} else {
				FlightRoute route = FlightRoute.decide(this, npcStart, goal, range2, heightOf(owner), flightTargetHeight(target),
						sightTargetHeight(target), owner.passesWalls());
				goal = route.goal();
				if (route.setsPath()) {
					storedPath = new StoredPath(route.path());
					storedPath.setIndex(1); // A generated path starts at index 1, see moveToGoal
					stage = 0;
				}
			}
		} else if (!remembered && ringAllowed && range2 > 0f) {
			float[] endpoint = storedPathEndpoint(goal, npcStart);
			if (endpoint != null) {
				goal = endpoint;
			} else {
				float[] approach = ringApproach(target, goal, range2, npcStart);
				if (approach != null) {
					goal = approach;
					searchFlag = 1;
				}
			}
		}

		// Main call, at the remembered point when there is one.
		int ignoreId = target.getObjectId();
		float[] mainGoal = remembered ? rememberedPoint.clone() : goal;
		// Only the plain goal arrives within range2. The remembered point and the ring approach
		// point are walked to exactly (range 0), else the NPC stops 'arrived' up to range2 away from them, outside its attack range.
		boolean exactPoint = remembered || searchFlag != flag;
		int code = moveToGoal(mainGoal, ignoreId, exactPoint ? 0f : range2, MAIN_CALL_FLAGS);

		// Ring search, when the call neither moved nor arrived nor was cancelled, and no point is remembered.
		if (code != MOVED && code != ARRIVED && code != CANNOT_MOVE && code != NO_TRY_PATH_FIND
				&& !remembered) {
			// the ring lies around the target itself, so it takes the range around the target, not the range around the predicted goal
			if (RING_MIN_RANGE2 <= rangeToTarget2) {
				code = searchRing(target, rangeToTarget2, searchFlag, ignoreId, goal, code, npcStart);
			} else {
				code = FAILED;
			}
		}

		// Return code, failure time and failure goal.
		return finish(code, remembered, goal, npcStart, tp, rangeToTarget2);
	}

	/**
	 * The ring permission without the remembered point and without the path term. Conditions A to E: range2 not
	 * positive or flag set (A), the radius sum squared not above range2 (B), the list head type not 1 (C), fewer than 2 attackers
	 * without collision (D), and a target that is a door NPC (E, {@link AbyssNpcType#DOOR}). The path term is added by the caller.
	 */
	private boolean ringPermitted(Creature target, float range2, int flag) {
		if (range2 <= 0f || flag != 0) {
			return false;
		}
		float sum = PositionUtil.getBoundRadius(target) + PositionUtil.getBoundRadius(owner) + RING_CLEARANCE;
		if (sum * sum <= range2) {
			return false;
		}
		if (!owner.getAi().isInState(AIState.FIGHT)) { // the attack state is checked at the head of the state stack (value 1)
			return false;
		}
		if (target.getAttackSlots().count() < 2) {
			return false;
		}
		if (target instanceof Npc npc && npc.getAbyssNpcType() == AbyssNpcType.DOOR) {
			return false;
		}
		return true;
	}

	/**
	 * The range around the goal point that keeps the NPC within the given range of the target itself. The goal is the target position moved
	 * onto the ground, so it can lie a bit off the target; an NPC that stops within the returned range of the goal is within {@code range2} of
	 * the target (triangle inequality). This range does not use a height-based formula, which can let the NPC stop slightly
	 * outside the range the attack check uses, so the NPC counted as arrived, did not attack and did not walk on.
	 *
	 * @param range2 squared range around the target
	 * @return the squared range around the goal, 0 if the goal is farther from the target than the range
	 */
	static float rangeAroundGoal(float range2, float[] goal, float[] target) {
		float offset = (float) Math.sqrt(sq3(goal, target));
		float range = Math.max(0f, (float) Math.sqrt(range2) - offset);
		return range * range;
	}

	/**
	 * A stored path with waypoints left.
	 */
	private boolean hasPathToMove() {
		StoredPath stored = storedPath;
		return stored != null && stored.index() < stored.points().length;
	}

	/**
	 * The ring search. Twelve directions, 30 degrees apart, starting at the direction from the NPC to the target. A candidate
	 * needs a ground point inside the boundary (its z is the ground height of the query), a node, and a free line of sight to the
	 * target. The main call then walks to the candidate.
	 * A call that moves or arrives remembers the candidate. The function returns the code of the last main call, or 5 on the time limit.
	 *
	 * @param goal the current goal, replaced by the candidate on success
	 */
	private int searchRing(Creature target, float range2, int flag, int ignoreId, float[] goal, int code, float[] npcStart) {
		float[] tp = positionOf(target);
		float[] npcNow = position();
		float reach = Math.min((float) Math.sqrt(Math.max(range2, 0f)), RING_MAX_RADIUS);
		float zp = tp[2] + Math.max(Math.abs(tp[2] - npcStart[2]) + RING_HEIGHT_ADD, RING_MAX_RADIUS);
		float boundary = flag != 0 ? range2 : RING_BOUNDARY;
		float margin = Math.max(boundary * RING_MARGIN_SHARE, RING_MARGIN_MIN);
		float limit = boundary - margin;
		int base = AttackSlots.directionIndex(npcNow, tp, 0);
		long start = System.currentTimeMillis();
		int last = code;
		for (int k = 0; k < RING_STEPS; k++) {
			if (System.currentTimeMillis() - start > RING_TIME_LIMIT_MS) {
				return NO_TRY_PATH_FIND;
			}
			int dir = (base + RING_STEP_DIRS * k) % PositionUtil.HEADING_STEPS_PER_TURN;
			float[] candidate = ringCandidate(tp, zp, dir, reach, limit);
			if (candidate == null || graph.findNodeAtPosition(candidate) < 0 || !seesFrom(candidate, target)) {
				continue;
			}
			last = moveToGoal(candidate, ignoreId, 0f, MAIN_CALL_FLAGS); // The ring candidate is walked to exactly
			if (last == MOVED || last == ARRIVED) {
				rememberedTargetId = target.getObjectId();
				System.arraycopy(tp, 0, rememberedTarget, 0, 3);
				System.arraycopy(candidate, 0, rememberedPoint, 0, 3);
				failTimeMs = 0;
				System.arraycopy(candidate, 0, goal, 0, 3);
				return last;
			}
			if (last == CANNOT_MOVE || last == NO_TRY_PATH_FIND) {
				return last;
			}
		}
		return last;
	}

	/**
	 * The ring approach. Candidates lie on the ring of radius f times sqrt(range2) around the goal xy, in the NPC's attack direction.
	 * The ground query starts at the goal height plus 2.0, and the candidate takes the xyz of its output (the ground height is out.z).
	 * The candidate must pass, in this order: the ground query, the distance to the target within range2 (3D, with the ground z), the
	 * shortcut test, and the view from the candidate on the target ({@link #seesFrom}). The first candidate that passes is returned.
	 *
	 * @return the candidate, or null when none passes
	 */
	private float[] ringApproach(Creature target, float[] goal, float range2, float[] npcPos) {
		float[] tp = positionOf(target);
		int dir = owner.getAttackDirIndex();
		float radius = (float) Math.sqrt(Math.max(range2, 0f));
		float lift = goal[2] + RING_APPROACH_LIFT;
		for (float f : RING_APPROACH_FACTORS) {
			float[] onGround = groundAt(goal[0] + f * radius * COS[dir], goal[1] + f * radius * SIN[dir], lift);
			if (onGround == null) {
				continue;
			}
			float[] candidate = {onGround[0], onGround[1], onGround[2]};
			if (sq3(tp, candidate) > range2) {
				continue;
			}
			if (shortcutFree(npcPos, candidate) && seesFrom(candidate, target)) {
				return candidate;
			}
		}
		return null;
	}

	/**
	 * Whether the NPC would see the target from the point, with the check the attack uses ({@link GeoService#canSee}). This is the only line of sight check, so a point the navigation accepts is a point
	 * the NPC can attack from.
	 */
	private boolean seesFrom(float[] point, Creature target) {
		return GeoService.getInstance().canSee(owner, point[0], point[1], point[2], target);
	}

	/**
	 * The shortcut test. Both ends map to nodes, the link walk joins them, and the direct walk check from
	 * the NPC to the candidate is free.
	 *
	 * <p>This branch is taken when the world has path data (its node table and its portal table). A navigator only exists for a world with a graph, so the branch is always the right one here.
	 */
	private boolean shortcutFree(float[] from, float[] to) {
		return LinkWalk.isWalkable(graph, this, from, to) && walks.directWalk(from, to);
	}

	/**
	 * The stored path endpoint rule. It applies when the stored path is not finished,
	 * the goal equals the path endpoint within the tolerance, and the goal is not the NPC's position. Then the goal becomes the endpoint.
	 *
	 * @return the endpoint when the rule applies, else null
	 */
	private float[] storedPathEndpoint(float[] goal, float[] current) {
		float[] end = goal.clone();
		return hasPathTo(end, current) ? end : null;
	}

	/**
	 * One ring candidate in direction {@code dir}. Every ground query starts at height {@code zp}. The first try is 0.75 times the
	 * reach around the target. A candidate takes the xyz of the query output (out.z is the ground height), and it is taken when it lies inside
	 * the boundary with that z. Otherwise the second try (0.3751 times the reach) is taken when it is inside. When the first ground query
	 * fails, the try at 2.0 is taken when it is inside. Returns null when no candidate is inside the boundary.
	 */
	private float[] ringCandidate(float[] tp, float zp, int dir, float reach, float limit) {
		float c = COS[dir];
		float s = SIN[dir];
		float[] first = groundAt(tp[0] + reach * RING_SCALE * c, tp[1] + reach * RING_SCALE * s, zp);
		if (first != null) {
			if (inBoundary(tp, first, limit)) {
				return first.clone();
			}
			float[] second = groundAt(tp[0] + reach * RING_SECOND_SCALE * c, tp[1] + reach * RING_SECOND_SCALE * s, zp);
			return candidateAt(second, tp, limit);
		}
		float[] far = groundAt(tp[0] + RING_MAX_RADIUS * c, tp[1] + RING_MAX_RADIUS * s, zp);
		return candidateAt(far, tp, limit);
	}

	/**
	 * A ground query output as a candidate, when it lies inside the boundary (its z is the ground height).
	 */
	private static float[] candidateAt(float[] onGround, float[] tp, float limit) {
		if (onGround == null) {
			return null;
		}
		return inBoundary(tp, onGround, limit) ? onGround.clone() : null;
	}

	/**
	 * True when the squared distance from the target to the point is below the limit (strict comparison).
	 */
	private static boolean inBoundary(float[] tp, float[] p, float limit) {
		return sq3(tp, p) < limit;
	}

	/**
	 * Return code, failure time and failure goal. A move (0) and a cancelled search (4) clear the failure time. A failure sets it
	 * when it is 0. Code 2 counts as a failure only when the NPC is out of range and no point is remembered. The codes 5 and the summon
	 * with the homing state change nothing.
	 */
	private int finish(int code, boolean remembered, float[] goal, float[] npcStart, float[] tp, float range2) {
		switch (code) {
			case MOVED:
			case CANNOT_MOVE:
				failTimeMs = 0;
				return code;
			case NO_TRY_PATH_FIND:
				return code;
			case ARRIVED:
				if (remembered || sq3(tp, npcStart) < range2) {
					return code;
				}
				break;
			default:
				break;
		}
		if (failTimeMs == 0) {
			failTimeMs = System.currentTimeMillis();
			lastFailGoal = goal.clone();
			lastFailSnapshot = blockedSnapshot;
		}
		return code;
	}

	// ---- MoveToGoal: the path to a point

	/**
	 * The NPC moved (return 0).
	 */
	public static final int MOVED = 0;
	/**
	 * The move failed (return 1).
	 */
	public static final int FAILED = 1;
	/**
	 * The NPC arrived (return 2).
	 */
	public static final int ARRIVED = 2;
	/**
	 * The NPC cannot move (return 4).
	 */
	public static final int CANNOT_MOVE = 4;
	/**
	 * The ring search was too slow (return 5, NoTryPathFind). The chase starts no further search in this call, and the failure time
	 * ("failing since") is not started.
	 */
	public static final int NO_TRY_PATH_FIND = 5;

	/**
	 * Flag bit 2, value 2: the look point is not set ({@code flags & 2}).
	 */
	static final int FLAG_KEEP_LOOK = 2;
	/**
	 * Flag bit 3, value 4: the walk takes the whole straight stage of the path as one step, like the way home. Used by the
	 * returning NPC only, see {@link #walkStage}.
	 */
	static final int FLAG_WHOLE_STAGE = 4;
	/**
	 * Largest distance in metres a path point may lie off the straight line of a stage and still belong to it. Path points are graph nodes, so the
	 * tolerance only absorbs float rounding and the small bends of the smoothed path.
	 */
	private static final float STAGE_TOLERANCE = 0.1f;
	/**
	 * Squared {@link #STAGE_TOLERANCE}.
	 */
	private static final float STAGE_TOLERANCE_SQUARED = STAGE_TOLERANCE * STAGE_TOLERANCE;
	/**
	 * Squared distance to the last failed goal up to which no search runs: 1.5 m (2.25).
	 */
	static final float LAST_FAIL_RANGE2 = 2.25f;
	/**
	 * Tolerance added to range2 for "already there" (1e-4, a double).
	 */
	static final double ARRIVE_TOLERANCE = 1e-4;

	/**
	 * Moves the NPC towards {@code goal}.
	 *
	 * @param goal     goal point {x, y, z}; not changed (the method works on a copy)
	 * @param ignoreId id that the search and the walk step ignore
	 * @param range2   squared range; the NPC counts as arrived within it
	 * @param flags    caller flags; bit 2 keeps the look point, and 0 resets the arrival flag
	 * @return one of {@link #MOVED}, {@link #FAILED}, {@link #ARRIVED}, {@link #CANNOT_MOVE}
	 */
	public int moveToGoal(float[] goal, int ignoreId, float range2, int flags) {
		if (!owner.isInWorld()) {
			return FAILED;
		}
		if (!owner.canPerformMove()) {
			return CANNOT_MOVE;
		}
		float[] target = goal.clone();
		float[] current = position();
		if ((double) sq3(target, current) < (double) range2 + ARRIVE_TOLERANCE) {
			return ARRIVED;
		}
		// a changed set of blocked nodes (a door opened or closed) makes the failed goal worth a new search
		if (blockedSnapshot != lastFailSnapshot) {
			lastFailGoal = noFailGoal();
		}
		if (sq3(target, lastFailGoal) <= LAST_FAIL_RANGE2) {
			return FAILED;
		}
		if (hasPathTo(target, current)) {
			return walk(target, ignoreId, range2, flags);
		}
		// Shared by the footprint passes of this call only: the walk checks do not depend on the footprint, so the second pass reuses them.
		WalkChecks memo = new MemoWalkChecks(walks);
		float[][] found;
		if (owner.isFlying()) {
			found = flightPath(current, target);
		} else if (firstFootprintSteps(owner) == 0) {
			found = pathOf(search(current, target, 0, memo));
		} else {
			SearchResult first = search(current, target, firstFootprintSteps(owner), memo);
			found = pathOf(first);
			// the retry without footprint runs only at the node limit or for a too long node chain
			if (found == null && needsFootprintFallback(first.status())) {
				found = pathOf(search(current, target, 0, memo));
			}
		}
		if (found != null) {
			// A found path starts at index 1: point 0 is the NPC's own start position.
			StoredPath path = new StoredPath(found);
			path.setIndex(1);
			storedPath = path;
			stage = 0;
			lastFailGoal = noFailGoal(); // a found path ends the run of failures
			int code = walk(target, ignoreId, range2, flags);
			if (AILogger.isMoveLogging(owner) && (code != MOVED || !controller.isStepCurved())) {
				NavigationDebug.renderNpcPath(owner, found);
			}
			return code;
		}

		if (AILogger.isMoveLogging(owner)) {
			NavigationDebug.renderNpcPath(owner, null);
		}
		lastFailGoal = target;
		lastFailSnapshot = blockedSnapshot;
		return FAILED;
	}

	/**
	 * True when the stored path ends at the goal (1e-4 per axis), is not yet finished, and the
	 * NPC is not already on the goal. The goal is then replaced by the exact path end.
	 */
	private boolean hasPathTo(float[] goal, float[] current) {
		StoredPath stored = storedPath;
		if (stored == null || stored.end() == null || !sameSpot(goal, stored.end())) {
			return false;
		}
		if (stored.index() >= stored.points().length || sameSpot(current, goal)) {
			return false;
		}
		System.arraycopy(stored.end(), 0, goal, 0, 3);
		return true;
	}

	/**
	 * The path of a flying NPC to a goal: the straight two-point path when the flier's check of the walk passes (goal inside the map and one
	 * free ray, no lift, see {@link MovementCheck}). No graph search runs for a flier. A blocked goal gives no path and clears the stored path,
	 * as a failed search does. A flier that passes walls passes the check without a ray, see {@link MovementCheck#walkStop}.
	 */
	private float[][] flightPath(float[] start, float[] goal) {
		if (walks.directWalk(start, goal)) {
			return new float[][]{start.clone(), goal.clone()};
		}
		storedPath = null;
		return null;
	}

	/**
	 * One search. The result carries the search status. An empty result counts as no path and clears the stored path.
	 */
	private SearchResult search(float[] start, float[] goal, int footprintSteps, WalkChecks checks) {
		SearchResult route = PathSearch.findRoute(graph, owner.getWorldId(), start, goal, footprintSteps, this, checks);
		if (route.points().length > 0) {
			return route;
		}
		if (AILogger.isMoveLogging(owner)) {
			AILogger.moveinfo(owner, "find path failed: status=" + route.status() + " footprint=" + footprintSteps + " from=" + Arrays.toString(start) + " ("
					+ graph.describePoint(start) + ") to=" + Arrays.toString(goal) + " (" + graph.describePoint(goal) + ")");
		}
		// A failed search frees the stored path.
		storedPath = null;
		return route;
	}

	/**
	 * Walks one step on the stored path. The index is written back only on code
	 * {@link #MOVED}. Code {@link #ARRIVED} clears the path, and code 1 keeps it as it is.
	 */
	private int walk(float[] goal, int ignoreId, float range2, int flags) {
		StoredPath stored = storedPath;
		if ((flags & FLAG_WHOLE_STAGE) != 0) {
			return walkStage(stored);
		}
		StoredPath local = new StoredPath(stored.points(), stored.end());
		local.setIndex(stored.index());
		float[] pos = position();
		int code = step(stepLength(), goal, range2, pos, ignoreId, local);
		switch (code) {
			case MOVED:
				stored.setIndex(local.index());
				float[] look = stepLook.clone();
				float[] newPos = stepPosition.clone();
				int f;
				if ((flags & FLAG_KEEP_LOOK) != 0) {
					f = 0;
				} else if (!sameSpot(goal, look)) {
					f = 1;
				} else {
					f = flags;
				}
				order(look, newPos, headingTowards(pos, newPos), f);
				if (stage == STAGE_ON_WAYPOINT) {
					stage = STAGE_ADVANCE;
					System.arraycopy(newPos, 0, advanceEnd, 0, 3);
				}
				return MOVED;
			case ARRIVED:
				storedPath = null;
				return ARRIVED;
			case CANNOT_MOVE:
				return CANNOT_MOVE;
			default:
				return FAILED;
		}
	}

	/**
	 * Walks the whole straight stage of the stored path from the NPC as one step: from the NPC to the last path point that still lies on the same
	 * line (see {@link #stageEnd}). The step takes the length of the stage divided by the speed, its goal is the end of the stage and its mask is
	 * start mask of {@link #startMask} (with the turn bit when a turn penalty applies, like any other step). One step is one movement packet, so a way home of
	 * several stages sends one packet per stage. The stored path index is set to the end of the stage, and the next walk starts from there.
	 *
	 * <p>The speed is read when the stage starts only, not again at its end. The
	 * segments between two path points were checked by the search already, so the stage runs no ray check of its own: a ray from the start to
	 * the end of a stage would hit the ground of every hill the stage crosses.
	 *
	 * <p>A stage has no length limit: it ends where the path turns. The way home has stages of 36 m and 61 m too.
	 *
	 * @param stored the stored path; its index is changed in place
	 * @return {@link #MOVED}, {@link #ARRIVED} or {@link #CANNOT_MOVE}
	 */
	private int walkStage(StoredPath stored) {
		float[][] points = stored.points();
		int count = points.length;
		float[] pos = position();
		int index = stored.index();
		while (index < count && sameSpot(pos, points[index])) {
			index++;
		}
		stored.setIndex(index);
		if (index >= count) {
			storedPath = null;
			return ARRIVED;
		}
		float speed = owner.getGameStats().getMovementSpeedFloat();
		if (speed <= 0f) {
			return CANNOT_MOVE;
		}
		int end = stageEnd(pos, points, index);
		float[] endPoint = points[end];
		float length = (float) Math.sqrt(sq3(pos, endPoint));
		int heading = headingTowards(pos, endPoint);
		// only the first stage of a walk that starts from standing may turn on an arc; a stage that continues around a corner runs straight
		ArcPath arc = controller.isRandomWalkStage() && controller.startsFromStanding() ? randomWalkArcOrNull(owner, pos, endPoint, heading) : null;
		float stageLength = arc != null ? (float) arc.totalLength() : length;
		int durationMs = Math.max(MIN_STEP_MS, (int) Math.ceil(stageLength / speed * 1000f));
		boolean turn = !controller.isRandomWalkStage() && turnTakesPenalty(owner, pos, endPoint, heading);
		stage = 0;
		stored.setIndex(end);
		controller.beginStep(new MoveStep(pos, endPoint, endPoint, (byte) heading, controller.stageMask(turn, arc != null), startMsFor(turn),
				durationMs, speed, arc), stored);
		return MOVED;
	}

	/**
	 * The last path point from {@code index} on that still lies on the straight line from {@code from}: the end of the stage. Every point between
	 * {@code index} and the candidate must lie on the segment from {@code from} to the candidate, see {@link #isOnSegment}.
	 */
	private static int stageEnd(float[] from, float[][] points, int index) {
		int end = index;
		for (int candidate = index + 1; candidate < points.length; candidate++) {
			boolean straight = true;
			for (int point = index; point < candidate && straight; point++) {
				straight = isOnSegment(from, points[candidate], points[point]);
			}
			if (!straight) {
				break;
			}
			end = candidate;
		}
		return end;
	}

	/**
	 * Whether the point lies on the segment from {@code from} to {@code to}, within {@link #STAGE_TOLERANCE}.
	 */
	private static boolean isOnSegment(float[] from, float[] to, float[] point) {
		float dx = to[0] - from[0];
		float dy = to[1] - from[1];
		float dz = to[2] - from[2];
		float lengthSquared = dx * dx + dy * dy + dz * dz;
		if (lengthSquared <= 0f) {
			return false;
		}
		float px = point[0] - from[0];
		float py = point[1] - from[1];
		float pz = point[2] - from[2];
		float along = (px * dx + py * dy + pz * dz) / lengthSquared;
		if (along < 0f || along > 1f) {
			return false;
		}
		float ox = px - along * dx;
		float oy = py - along * dy;
		float oz = pz - along * dz;
		return ox * ox + oy * oy + oz * oz <= STAGE_TOLERANCE_SQUARED;
	}

	/**
	 * Heading (the look computation): (int)(((atan2(dy, dx) * 180 / PI) + 1.5) / 3),
	 * and {@link PositionUtil#HEADING_STEPS_PER_TURN} is added to a negative result. The arithmetic runs in float, in this order.
	 */
	static int headingTowards(float[] from, float[] to) {
		float dx = to[0] - from[0];
		float dy = to[1] - from[1];
		float angle = (float) Math.atan2(dy, dx);
		int step = (int) (((angle * 180f) / (float) Math.PI + 1.5f) / 3f);
		return step < 0 ? step + PositionUtil.HEADING_STEPS_PER_TURN : step;
	}

	// ---- MoveByPath: one step on the path

	/**
	 * Shortest step that is walked.
	 */
	static final float MIN_STEP = 0.1f;
	/**
	 * Default lift of the ray above the ground (1.5).
	 */
	static final float LIFT_DEFAULT = 1.5f;
	/**
	 * Upper bound of the lift taken from the radius height (2.0).
	 */
	static final float LIFT_MAX = 2.0f;
	/**
	 * A lifted Z within this distance of the target lift gets an extra lift (0.5).
	 */
	static final float LIFT_NEAR = 0.5f;
	/**
	 * Extra lift added in that case (1.0).
	 */
	static final float LIFT_EXTRA = 1.0f;
	/**
	 * Number of ray hits in a row after which the segment counts as blocked (9).
	 */
	static final int RAY_ATTEMPTS = 9;
	/**
	 * Share of the goal radius the walk stops at (0.9).
	 */
	static final float GOAL_RADIUS_FACTOR = 0.9f;
	/**
	 * Step of the fallback search in the radius solver (0.005).
	 */
	static final float RADIUS_T_STEP = 0.005f;

	/**
	 * Stage set when the step put the NPC on (or under) the waypoint (stage value 1). The walk turns it into {@link #STAGE_ADVANCE} once the step is
	 * sent.
	 */
	static final int STAGE_ON_WAYPOINT = 1;
	/**
	 * Stage set when the step to the waypoint was sent; the next call moves the index on (stage value 2).
	 */
	static final int STAGE_ADVANCE = 2;

	private static final int RAY_CLEAR = 0;
	private static final int RAY_FAILED = 1;
	private static final int RAY_EXHAUSTED = 2;

	/**
	 * Stores the look point and the new position of a walk step in {@link #stepLook} and {@link #stepPosition}, and returns the code.
	 */
	private int stepResult(int code, float[] look, float[] position) {
		System.arraycopy(look, 0, stepLook, 0, 3);
		System.arraycopy(position, 0, stepPosition, 0, 3);
		return code;
	}

	/**
	 * Walks one step from {@code current} towards the path.
	 *
	 * @param step       step length S in metres
	 * @param goal       goal point G
	 * @param goalRadius squared goal radius R; a value of 0 or less means there is no goal radius
	 * @param current    current position C
	 * @param ignoreId   id that the ray and the ground query ignore
	 * @param path       path and index, the index is changed in place
	 */
	private int step(float step, float[] goal, float goalRadius, float[] current, int ignoreId, StoredPath path) {
		float[] look = current.clone();
		float[] pos = current.clone();
		if (step < MIN_STEP) {
			return stepResult(CANNOT_MOVE, look, pos);
		}
		float[] cur = current.clone();
		float[][] points = path.points();
		int count = points.length;
		if (!PositionUtil.isInsideMap(owner.getWorldId(), cur[0], cur[1]) || count < 1) {
			return stepResult(FAILED, look, pos);
		}
		boolean flying = owner.isFlying();
		float lift = liftHeight(RADIUS_HEIGHT);
		// the waypoint counts as reached only when the NPC stands at the planned end of the step to it; a cut-short step walks to it again
		if (stage == STAGE_ADVANCE && sameSpot(cur, advanceEnd)) {
			path.setIndex(path.index() + 1);
			if (path.index() >= count) {
				// the last waypoint was reached by the step before: the walk ends here, as the loop below would end it
				stage = 0;
				return stepResult(ARRIVED, look, pos);
			}
		}
		stage = 0;

		while (true) {
			int i = path.index();
			if (i >= count) {
				return stepResult(FAILED, look, pos);
			}
			float[] wp = points[i];
			if (sameSpot(cur, wp)) {
				path.setIndex(i + 1);
				if (i + 1 >= count) {
					return stepResult(ARRIVED, look, pos);
				}
				continue;
			}
			look = wp.clone();
			float dx = wp[0] - cur[0];
			float dy = wp[1] - cur[1];
			float dz = wp[2] - cur[2];
			float dist = (float) Math.sqrt(dy * dy + dx * dx + dz * dz);

			if (dist <= step) {
				// Waypoint within reach of this step.
				if (goalRadius <= 0f || goalRadius < sq3(goal, wp)) {
					pos = wp.clone();
					stage = STAGE_ON_WAYPOINT;
					return stepResult(MOVED, look, pos);
				}
				float t = solveRadius(cur, new float[]{dx, dy, dz}, goal, GOAL_RADIUS_FACTOR * goalRadius);
				float[] x = {cur[0] + t * dx, cur[1] + t * dy, cur[2] + t * dz};
				if (!flying && !sameXY(cur, wp)) {
					if (rayLoop(x, cur, wp, lift, ignoreId) == RAY_FAILED) {
						return stepResult(FAILED, look, pos);
					}
				}
				float[] placed = place(x, flying);
				if (placed == null) {
					return stepResult(FAILED, look, pos);
				}
				if (goalRadius < sqXY(goal, placed)) {
					look = wp.clone();
					pos = wp.clone();
				} else {
					look = placed.clone();
					pos = placed.clone();
				}
				if (!sameSpot(cur, pos)) {
					if (t >= 1f) {
						stage = STAGE_ON_WAYPOINT;
					}
					return stepResult(MOVED, look, pos);
				}
				path.setIndex(i + 1);
				if (i + 1 >= count) {
					return stepResult(ARRIVED, look, pos);
				}
				continue;
			}

			// Partial step: the distance to the waypoint is larger than the step length.
			boolean atGoal = goalRadius > 0f && sameSpot(wp, goal) && sq3(goal, cur) < step * step + goalRadius;
			float t = atGoal ? solveRadius(cur, new float[]{dx, dy, dz}, wp, GOAL_RADIUS_FACTOR * goalRadius) : step / dist;
			float[] x = {cur[0] + t * dx, cur[1] + t * dy, cur[2] + t * dz};
			if (!flying && !sameXY(cur, wp)) {
				int ray = rayLoop(x, cur, wp, lift, ignoreId);
				if (ray == RAY_FAILED) {
					return stepResult(FAILED, look, pos);
				}
				if (ray == RAY_EXHAUSTED) {
					stage = STAGE_ON_WAYPOINT;
				}
			}
			float[] placed = place(x, flying);
			if (placed == null) {
				return stepResult(FAILED, look, pos);
			}
			if (!flying && sq3(goal, placed) <= goalRadius) {
				look = placed.clone();
			}
			pos = placed.clone();
			if (!sameSpot(cur, pos)) {
				return stepResult(MOVED, look, pos);
			}
			stage = 0; // no movement was sent: the stage of a ray end at this waypoint must not reach the next walk
			path.setIndex(i + 1);
			if (i + 1 >= count) {
				return stepResult(ARRIVED, look, pos);
			}
		}
	}

	/**
	 * Ray loop of the segment check. {@code x} is the candidate point. Its Z
	 * is lifted by {@code lift} and then follows every hit. On {@link #RAY_EXHAUSTED}, {@code x} is set to the waypoint.
	 */
	private int rayLoop(float[] x, float[] cur, float[] wp, float lift, int ignoreId) {
		x[2] += lift;
		float[] from = {cur[0], cur[1], cur[2] + lift};
		float[] to = {wp[0], wp[1], wp[2] + lift};
		int left = RAY_ATTEMPTS;
		do {
			float[] hit = nearestHit(from, to, ignoreId, MovementCheck.RAY_MIN_LENGTH);
			if (hit == null || sameXY(hit, wp) || sqXY(hit, wp) < sqXY(x, wp)) {
				return RAY_CLEAR;
			}
			float[] floor = groundAt(hit[0], hit[1], hit[2] + lift);
			if (floor == null) {
				return RAY_FAILED;
			}
			from[0] = floor[0];
			from[1] = floor[1];
			x[2] = floor[2] + lift;
			if (Math.abs(x[2] - (wp[2] + lift)) < LIFT_NEAR) {
				x[2] += LIFT_EXTRA;
			}
			from[2] = x[2];
			left--;
		} while (left > 0);
		x[0] = wp[0];
		x[1] = wp[1];
		x[2] = wp[2];
		return RAY_EXHAUSTED;
	}

	/**
	 * Box check and, for a walking NPC, the ground under {@code x} (the block after the ray loop). Returns the
	 * point to move to, or null when the step fails.
	 */
	private float[] place(float[] x, boolean flying) {
		if (!PositionUtil.isInsideMap(owner.getWorldId(), x[0], x[1])) {
			return null;
		}
		if (flying) {
			return x;
		}
		return groundAt(x[0], x[1], x[2]);
	}

	/**
	 * Lift above the ground: the radius height, clamped to [LIFT_DEFAULT, LIFT_MAX].
	 */
	static float liftHeight(float radiusHeight) {
		if (radiusHeight > LIFT_DEFAULT) {
			return Math.min(radiusHeight, LIFT_MAX);
		}
		return LIFT_DEFAULT;
	}

	/**
	 * Solves for the parameter t with |start + dir * t - target|^2 = r2. The quadratic gives the entry root.
	 * If no discriminant exists the result is 1.0. If the root lies outside [0, 1] the search starts at 0 and steps by
	 * {@link #RADIUS_T_STEP} until the point is inside, or t passes 1.0. The result can therefore be up to 1.005.
	 */
	static float solveRadius(float[] start, float[] dir, float[] target, float r2) {
		float gx = target[0] - start[0];
		float gy = target[1] - start[1];
		float gz = target[2] - start[2];
		float a = dir[0] * dir[0] + dir[1] * dir[1] + dir[2] * dir[2];
		float t = 0f;
		if (a >= DIRECTION_NONZERO_TOLERANCE || a <= -DIRECTION_NONZERO_TOLERANCE) {
			float b = -2f * (dir[0] * gx + dir[1] * gy + dir[2] * gz);
			float disc = b * b - (gx * gx + gy * gy + gz * gz - r2) * a * 4f;
			if (disc < 0f) {
				return 1f;
			}
			if (disc == 0f) {
				t = -b / (2f * a);
			} else {
				t = (-b - (float) Math.sqrt(disc)) / (2f * a);
			}
			if (!(t >= 0f && t <= 1f)) {
				t = 0f;
			}
		}
		if (t <= 1f) {
			do {
				float px = target[0] - (start[0] + dir[0] * t);
				float py = target[1] - (start[1] + dir[1] * t);
				float pz = target[2] - (start[2] + dir[2] * t);
				if (py * py + px * px + pz * pz <= r2) {
					break;
				}
				t += RADIUS_T_STEP;
			} while (t <= 1f);
		}
		return t;
	}

	/**
	 * True when every axis of the two points differs by less than {@link PathSearch#SAME_POINT_TOLERANCE}.
	 */
	static boolean sameSpot(float[] a, float[] b) {
		return sameXY(a, b) && Math.abs(a[2] - b[2]) < PathSearch.SAME_POINT_TOLERANCE;
	}

	/**
	 * True when x and y differ by less than {@link PathSearch#SAME_POINT_TOLERANCE}.
	 */
	static boolean sameXY(float[] a, float[] b) {
		return Math.abs(a[0] - b[0]) < PathSearch.SAME_POINT_TOLERANCE && Math.abs(a[1] - b[1]) < PathSearch.SAME_POINT_TOLERANCE;
	}

	/**
	 * Squared 3D distance.
	 */
	static float sq3(float[] a, float[] b) {
		return sq3(a, b[0], b[1], b[2]);
	}

	private static float sq3(float[] a, float x, float y, float z) {
		float dx = a[0] - x;
		float dy = a[1] - y;
		float dz = a[2] - z;
		return dy * dy + dx * dx + dz * dz;
	}

	/**
	 * Squared 2D distance in x and y.
	 */
	static float sqXY(float[] a, float[] b) {
		float dx = a[0] - b[0];
		float dy = a[1] - b[1];
		return dy * dy + dx * dx;
	}
}
