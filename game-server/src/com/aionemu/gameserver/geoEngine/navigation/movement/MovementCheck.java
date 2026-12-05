package com.aionemu.gameserver.geoEngine.navigation.movement;

import com.aionemu.gameserver.geoEngine.navigation.search.WalkChecks;
import com.aionemu.gameserver.geoEngine.navigation.search.WalkStop;
import com.aionemu.gameserver.utils.PositionUtil;

/**
 * Ground walk check for a search without an NPC. A walk from one point to another is free when the target lies inside the map
 * and the ground walk reaches it. The ground and ray queries come from a {@link GroundProbe}.
 *
 * <p>The ground walk advances in sub-steps of 1 m along the segment. Each sub-step finds the ground below it and checks the rise
 * and one ray. The stop point is the last ground point the walk reached, or {@code from} when no step was made.
 */
public final class MovementCheck implements WalkChecks {

	/** Points closer than this are the same point, no check is made. */
	private static final float SAME_POINT = 0.001f;
	/** Shorter rays give no hit. */
	private static final float RAY_MIN_LENGTH = 0.0316f;
	/** Lift of the ray above both points. */
	private static final float LIFT = 2.0f;
	/** Extension of the ray past its end. */
	private static final float EXTEND = 0.5f;
	/** Half the length of one sub-step, which is 1 m long. */
	private static final float RADIUS = 0.5f;
	/** Largest rise between two ground points. */
	private static final float MAX_RISE = 1.5f;
	/** Height above the higher end at which a sub-step ground query starts. */
	private static final float GROUND_QUERY_LIFT = 1.0f;
	/** Ignore id of the walk check. The server does not know the original object ids, so the value is always 0. */
	private static final int IGNORE_ID = 0;

	private final GroundProbe probe;
	private final int worldId;

	public MovementCheck(GroundProbe probe, int worldId) {
		this.probe = probe;
		this.worldId = worldId;
	}

	/**
	 * True when the walk from {@code from} to {@code to} is free.
	 */
	@Override
	public boolean directWalk(float[] from, float[] to) {
		return walkStop(from, to).clear();
	}

	/**
	 * The walk from {@code from} to {@code to} with its stop point. A walk whose target lies outside the map stops at {@code from}.
	 * Otherwise the ground walk decides, see {@link #groundWalk}.
	 */
	@Override
	public WalkStop walkStop(float[] from, float[] to) {
		if (!PositionUtil.isInsideMap(worldId, to[0], to[1])) {
			return blocked(from);
		}
		return groundWalk(from, to);
	}

	private static WalkStop clear(float[] to) {
		return new WalkStop(true, to.clone());
	}

	private static WalkStop blocked(float[] stop) {
		return new WalkStop(false, stop.clone());
	}

	/**
	 * Ground walk. A segment shorter than {@link #SAME_POINT} is free. A free ray over the whole segment is free. A segment of at most
	 * 1 m is blocked. A longer one is walked in sub-steps of 1 m along its 3D length, each step advancing in xy by the same fraction of
	 * its xy length. The last piece runs to {@code to}.
	 *
	 * <p>The stop point is the last ground point a sub-step reached. A blocked first step stops at {@code from}.
	 */
	private WalkStop groundWalk(float[] from, float[] to) {
		float length = distance(from, to);
		if (length < SAME_POINT) {
			return clear(to);
		}
		if (canWalkOneStep(from, to)) {
			return clear(to);
		}
		if (length <= 2f * RADIUS) {
			return blocked(from);
		}
		float stride = 2f * RADIUS;
		float xyFactor = stride / length;
		float dx = to[0] - from[0], dy = to[1] - from[1];
		float queryZ = Math.max(from[2], to[2]) + GROUND_QUERY_LIFT;
		float[] previous = from;
		for (float travelled = stride; travelled < length; travelled += stride) {
			float[] ground = probe.groundAt(previous[0] + dx * xyFactor, previous[1] + dy * xyFactor, queryZ);
			if (ground == null || ground[2] > previous[2] + MAX_RISE || !canWalkOneStep(previous, ground)) {
				return blocked(previous);
			}
			previous = ground;
		}
		// Last piece: the rise test on the target, then the ray to it.
		return to[2] <= previous[2] + MAX_RISE && canWalkOneStep(previous, to) ? clear(to) : blocked(previous);
	}

	/**
	 * One ray from {@code a} to {@code b}, both lifted by {@link #LIFT}, the end extended by {@link #EXTEND}.
	 * A 3D length below {@link #SAME_POINT} is free without a ray. A hit blocks.
	 */
	private boolean canWalkOneStep(float[] a, float[] b) {
		float length = distance(a, b);
		if (length < SAME_POINT) {
			return true;
		}
		float[] start = { a[0], a[1], a[2] + LIFT };
		float[] end = { b[0], b[1], b[2] + LIFT };
		float[] extended = { end[0] + (b[0] - a[0]) / length * EXTEND, end[1] + (b[1] - a[1]) / length * EXTEND,
			end[2] + (b[2] - a[2]) / length * EXTEND };
		return probe.nearestHit(start, extended, IGNORE_ID, RAY_MIN_LENGTH) == null;
	}

	private static float distance(float[] a, float[] b) {
		float dx = b[0] - a[0];
		float dy = b[1] - a[1];
		float dz = b[2] - a[2];
		return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
	}
}
