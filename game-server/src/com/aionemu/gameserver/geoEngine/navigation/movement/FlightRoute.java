package com.aionemu.gameserver.geoEngine.navigation.movement;

import java.util.function.BiPredicate;

import com.aionemu.gameserver.geoEngine.navigation.search.PathSearch;

/**
 * Goal choice of a flying NPC that walks to a creature target: the free-flight block. It runs when the stored path rule does not apply, and it
 * changes the goal of the main call or sets a new stored path. Pure logic: the ray queries come from a {@link GroundProbe}.
 *
 * <p>Steps, in order:
 * <ol>
 * <li>Two-point corner path: when the range is not zero and the goal lies below the NPC by more than 0.9 times the range, the path
 * {@code npc, (goal.xy, npc.z), goal} is taken if both of its sight tests pass.</li>
 * <li>Five attempts: the sight test from {@code (npc.xy, hs)} to {@code (goal.xy, ht)} is tried for the pairs of the table in
 * {@link #decide}. The first one that passes takes the two-point path {@code npc, goal}.</li>
 * <li>When the goal lies on the NPC's xy, the goal height becomes goal.z + T and the main call follows.</li>
 * <li>Vertical: when the NPC top lies below the target top and the vertical sight test passes, the goal becomes {@code (npc.xy, goal.z + T)}.</li>
 * <li>Nine steps of 2/3 m above the target top: the first step whose two sight tests pass becomes the goal.</li>
 * <li>Nothing passes: the goal stays unchanged and the main call decides.</li>
 * </ol>
 * Only steps 1 and 2 set a stored path (the corner path and the two-point path). The other outcomes change the goal only, and the main call
 * then tests the straight line from the NPC to the goal itself.
 *
 * <p>Heights: H is the NPC's bound radius upper value, T is the target's height (the player's bound radius upper value for a player, else
 * {@link #DEFAULT_TARGET_HEIGHT}). Both are used by the steps as written.
 *
 * <p>Sight tests: every test of the block is the line-of-sight function. A ray runs from
 * {@code (start.xy, start.z + hN)} to {@code (end.xy, end.z + hT)}, with hN = max(H, 2.0) and hT = max(target sight height, 2.0). When that
 * ray hits, the same ray runs again at half lifts, {@code (start.z + 0.5 hN)} to {@code (end.z + 0.5 hT)}. The sight test passes when either
 * ray is free. The points written in the steps are therefore lifted again, as the original function does. The sight height of the
 * target is the caller's: the target's bound radius upper value, halved for a door NPC, which is not the T of the steps above.
 *
 * <p>The can_pass_wall rule of the sight function is applied by the caller's flag: for an NPC that passes walls every sight test is free.
 *
 * <p>Not ported: the rule of the sight function that a ray outside the map gives the second try (the probe has no map), and the mode argument of
 * the sight function is not modelled. The log of the nothing-free case is not written.
 */
public final class FlightRoute {

	/** A range counts as zero when its absolute value is at most this (1e-4). */
	static final float RANGE_ZERO_TOLERANCE = 1e-4f;
	/** Factor of the range in the corner-path test (0.9). */
	static final float DROP_FACTOR = 0.9f;
	/** Factor of the NPC height for the middle attempts, and of the lifts of the second ray (0.5). */
	static final float HALF_FACTOR = 0.5f;
	/** Lower bound of the lifts of the sight function (max(height, 2.0)). */
	static final float SIGHT_MIN_LIFT = 2.0f;
	/** Spacing of the nine vertical steps in metres (2/3 m, not rounded to 0.667). */
	static final float VERTICAL_STEP = 0.6666667f;
	/** Number of vertical steps (k = 1..9). */
	static final int VERTICAL_STEPS = 9;
	/** Target height of a creature that is not a player (T = 2.0). */
	public static final float DEFAULT_TARGET_HEIGHT = 2.0f;
	/** Object id the ray ignores: none, the server does not know the original object ids (see MovementCheck). */
	static final int IGNORE_ID = 0;

	private final float[] goal;
	private final float[][] path;

	private FlightRoute(float[] goal, float[][] path) {
		this.goal = goal;
		this.path = path;
	}

	/**
	 * The decision for one main call.
	 *
	 * @param probe             the ray queries
	 * @param npc               the NPC position {x, y, z}
	 * @param goalPoint         the goal before the flight block {x, y, z}, not changed
	 * @param range2            the squared range of the call
	 * @param npcHeight         H, the NPC's bound radius upper value (no lower bound); the sight lift is max(H, 2.0)
	 * @param targetHeight      T, the player's height or {@link #DEFAULT_TARGET_HEIGHT}
	 * @param targetSightHeight the target height of the sight function: the target's bound radius upper value, halved for a door NPC;
	 *                          the sight lift is max(this, 2.0)
	 * @param passesWalls       true for an NPC that passes walls: every sight test is free
	 * @return the goal of the main call, and the stored path when the block set one
	 */
	public static FlightRoute decide(GroundProbe probe, float[] npc, float[] goalPoint, float range2, float npcHeight, float targetHeight,
			float targetSightHeight, boolean passesWalls) {
		float[] goal = goalPoint.clone();
		float h = npcHeight;
		float t = targetHeight;
		float npcLift = Math.max(h, SIGHT_MIN_LIFT);
		float targetLift = Math.max(targetSightHeight, SIGHT_MIN_LIFT);
		BiPredicate<float[], float[]> sight = passesWalls ? (start, end) -> true
				: (start, end) -> sightFree(probe, start, end, npcLift, targetLift);

		// Step 1: two-point corner path
		if (Math.abs(range2) > RANGE_ZERO_TOLERANCE && goal[2] < npc[2] && npc[2] - goal[2] > DROP_FACTOR * range2) {
			float[] corner = {goal[0], goal[1], npc[2]};
			if (sight.test(npc, corner) && sight.test(corner, goal)) {
				return withPath(new float[][] {npc.clone(), corner, goal.clone()}, goal);
			}
		}

		// Step 2: five attempts of (npc, hs) to (goal, ht), each sight test that passes gives the two-point path
		float[][] attempts = {
			{npc[2], goal[2] + t},
			{npc[2], goal[2]},
			{npc[2] + HALF_FACTOR * h, goal[2] + t},
			{npc[2] + h, goal[2]},
			{npc[2] + h, goal[2] + t}
		};
		for (float[] attempt : attempts) {
			if (sight.test(withZ(npc, attempt[0]), withZ(goal, attempt[1]))) {
				return withPath(new float[][] {npc.clone(), goal.clone()}, goal);
			}
		}

		// Step 3: goal on the NPC's xy, the goal height becomes the last attempt height
		if (sameXY(npc, goal)) {
			goal[2] = goal[2] + t;
			return goalOnly(goal);
		}

		// vertical sight from the NPC top to the target top
		if (npc[2] + h < goal[2] + t) {
			float[] above = {npc[0], npc[1], goal[2] + t};
			if (sight.test(withZ(npc, npc[2] + h), above)) {
				return goalOnly(above);
			}
		}

		// nine steps above the target top, each needs two free sight tests
		for (int k = 1; k <= VERTICAL_STEPS; k++) {
			float[] step = {npc[0], npc[1], goal[2] + t + k * VERTICAL_STEP};
			if (sight.test(withZ(npc, npc[2] + h), step) && sight.test(step, withZ(goal, goal[2] + t))) {
				return goalOnly(step);
			}
		}

		// Step 6: nothing free, the goal stays
		return goalOnly(goal);
	}

	/**
	 * The goal of the main call. A copy, the caller may change it.
	 */
	public float[] goal() {
		return goal.clone();
	}

	/**
	 * Whether the block set a stored path, which then has the goal as its end.
	 */
	public boolean setsPath() {
		return path != null;
	}

	/**
	 * The waypoints of the stored path, the first one is the NPC position. Null when the block set no path. A copy.
	 */
	public float[][] path() {
		if (path == null) {
			return null;
		}
		float[][] copy = new float[path.length][];
		for (int i = 0; i < path.length; i++) {
			copy[i] = path[i].clone();
		}
		return copy;
	}

	private static FlightRoute goalOnly(float[] goal) {
		return new FlightRoute(goal, null);
	}

	private static FlightRoute withPath(float[][] points, float[] goal) {
		return new FlightRoute(goal.clone(), points);
	}

	/**
	 * The line-of-sight function between two points: the ray at the lifted heights, and when it hits, the
	 * same ray at half lifts. Free when either ray is free. Rays shorter than the minimum length are free (see {@link MovementCheck}).
	 */
	static boolean sightFree(GroundProbe probe, float[] start, float[] end, float npcLift, float targetLift) {
		if (clear(probe, withZ(start, start[2] + npcLift), withZ(end, end[2] + targetLift))) {
			return true;
		}
		return clear(probe, withZ(start, start[2] + HALF_FACTOR * npcLift), withZ(end, end[2] + HALF_FACTOR * targetLift));
	}

	/** One ray free of hits (a null hit). */
	private static boolean clear(GroundProbe probe, float[] from, float[] to) {
		return probe.nearestHit(from, to, IGNORE_ID, MovementCheck.RAY_MIN_LENGTH) == null;
	}

	private static float[] withZ(float[] point, float z) {
		return new float[] {point[0], point[1], z};
	}

	private static boolean sameXY(float[] a, float[] b) {
		return Math.abs(a[0] - b[0]) < PathSearch.SAME_POINT_TOLERANCE && Math.abs(a[1] - b[1]) < PathSearch.SAME_POINT_TOLERANCE;
	}
}
