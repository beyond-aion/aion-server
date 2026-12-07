package com.aionemu.gameserver.geoEngine.navigation.movement;

import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.geoEngine.navigation.search.WalkChecks;
import com.aionemu.gameserver.geoEngine.navigation.search.WalkStop;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.utils.PositionUtil;

/**
 * Movement check of one walk step from {@code from} to {@code to} (like the walk check of the original). Pure logic: the ground and ray queries come from a {@link GroundProbe}, the NPC state from the {@link Npc}.
 *
 * <p>Order: a sitting NPC is blocked. Unless the NPC is in the Attack state, the target must lie inside the map ({@link PositionUtil#isInsideMap}). A
 * flier with pass-wall is free. A flier then takes the map bounds of the target and one ray without lift. A ground NPC takes the step
 * chain.
 *
 * <p>Not in this check:
 * <ul>
 * <li>The link walk of a ground NPC. It runs in the search, see {@link WalkChecks#usesLinkWalk()}: for a direct walk in
 * PathSearch, for a smoothed segment in PathBuilder.</li>
 * <li>The NPC move obstacle area (mask value 32 is not modelled). The server has no data for {@code npc_move_obstacle}.</li>
 * <li>The idle group rule: n = 0 blocks, n = 1 is free, otherwise the leader counts n times in the
 * centre. The idle leash. The server has no data for the group centre or for {@code idle_live_range}; the
 * walker groups are a different concept.</li>
 * <li>The creature test. The server's creature avoidance is in CreatureAvoidance, through the edge obstacles.</li>
 * <li>The footprint and the field object check: no footprint is read from the context.</li>
 * <li>The ignore id: it is always 0, and the ground probe ignores it anyway.</li>
 * </ul>
 *
 * <p>The stop point: a blocked walk reports the last ground point the step walk
 * reached, or {@code from} when no step was made. See {@link #walkStop}.</p>
 */
public final class MovementCheck implements WalkChecks {

	/** Points closer than this are the same point, no check is made (the first check of the segment walk and its minimum length). */
	static final float SAME_POINT = 0.001f;
	/** Length of the ray test (0.0316). Shorter segments give no hit. */
	public static final float RAY_MIN_LENGTH = 0.0316f;
	/** Lift of the ray above both points, NPC value (2.0). */
	static final float LIFT = 2.0f;
	/** Extension of the ray past its end, NPC value (0.5). */
	static final float EXTEND = 0.5f;
	/** Object radius r, NPC value (0.5). The sub-step length along the 3D segment is 2r. */
	static final float RADIUS = 0.5f;
	/** Largest rise between two ground points (1.5). */
	static final float MAX_RISE = 1.5f;
	/** Height above the higher end at which a sub-step ground query starts (the higher end plus 1.0). */
	static final float GROUND_QUERY_LIFT = 1.0f;
	/** Ignore id of the walk check, see the class comment. */
	static final int IGNORE_ID = 0;
	/** NameId that needs a second ray before it blocks (Sematariux). */
	static final int NAME_ID_SEMATARIUX = 216520;
	/** NameId that needs a second ray before it blocks (Padmarashka). */
	static final int NAME_ID_PADMARASHKA = 216580;

	private final GroundProbe probe;
	private final Npc npc;
	private final int worldId;

	public MovementCheck(GroundProbe probe, Npc npc) {
		this.probe = probe;
		this.npc = npc;
		this.worldId = 0;
	}

	/** Ground movement checks for a point-to-point search without an NPC. */
	public MovementCheck(GroundProbe probe, int worldId) {
		this.probe = probe;
		this.npc = null;
		this.worldId = worldId;
	}

	/**
	 * True when the NPC may walk from {@code from} to {@code to} (the walk without the link walk, see the class comment).
	 */
	@Override
	public boolean directWalk(float[] from, float[] to) {
		return walkStop(from, to).clear();
	}

	/**
	 * The walk from {@code from} to {@code to} with its stop point (the walk, its out parameter). A walk that is refused before
	 * any step stops at {@code from}. A ground walk stops at its last reached ground point, see {@link #groundWalk}.
	 * A walk with a non-finite coordinate is refused before any step.
	 */
	@Override
	public WalkStop walkStop(float[] from, float[] to) {
		if (!PositionUtil.isFinite(from) || !PositionUtil.isFinite(to)) {
			return blocked(from);
		}
		if (npc != null && isSitting()) {
			return blocked(from);
		}
		// Every NPC outside Attack passes the map bounds first. Attack skips them. A flier tests them again in its geometry.
		if ((npc == null || npc.getAi().getState() != AIState.FIGHT) && !PositionUtil.isInsideMap(worldId(), to[0], to[1])) {
			return blocked(from);
		}
		if (!usesLinkWalk()) {
			// a flier that passes walls has no ray test, the map bounds were tested above
			return npc.passesWalls() || flierWalk(from, to) ? clear(to) : blocked(from);
		}
		return groundWalk(from, to);
	}

	private int worldId() {
		return npc == null ? worldId : npc.getWorldId();
	}

	/**
	 * Sitting is the stance resting (active + resting) or sitting on a chair, see {@link CreatureState#isSitting}.
	 */
	private boolean isSitting() {
		return CreatureState.isSitting(npc.getState());
	}

	private static WalkStop clear(float[] to) {
		return new WalkStop(true, to.clone());
	}

	private static WalkStop blocked(float[] stop) {
		return new WalkStop(false, stop.clone());
	}

	/**
	 * Flier geometry: the target must lie inside
	 * the map, and one ray from {@code from} to {@code to} must be free, with no lift.
	 */
	private boolean flierWalk(float[] from, float[] to) {
		return PositionUtil.isInsideMap(worldId(), to[0], to[1]) && probe.nearestHit(from, to, IGNORE_ID, RAY_MIN_LENGTH) == null;
	}

	/**
	 * Ground NPC geometry (like the original). A segment shorter than {@link #SAME_POINT} is free. A free ray over the
	 * whole segment is free. A segment of at most 2r is blocked. A longer one is walked in sub-steps of 2r along its 3D length, each
	 * step advancing in xy by 2r·|Δxy|/|AB|. The last piece runs to {@code to}.
	 *
	 * <p>The stop point is the last ground point a sub-step reached. A
	 * blocked first step stops at {@code from}.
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
	 * A 3D length below {@link #SAME_POINT} is free without a ray. A hit blocks, except for the two NameIds that also need a second
	 * ray on the unextended line.
	 */
	boolean canWalkOneStep(float[] a, float[] b) {
		float length = distance(a, b);
		if (length < SAME_POINT) {
			return true;
		}
		float[] start = { a[0], a[1], a[2] + LIFT };
		float[] end = { b[0], b[1], b[2] + LIFT };
		float[] extended = { end[0] + (b[0] - a[0]) / length * EXTEND, end[1] + (b[1] - a[1]) / length * EXTEND,
			end[2] + (b[2] - a[2]) / length * EXTEND };
		if (probe.nearestHit(start, extended, IGNORE_ID, RAY_MIN_LENGTH) == null) {
			return true;
		}
		if (npc == null || !hasSecondRay(npc.getObjectTemplate().getL10nId())) {
			return false;
		}
		return probe.nearestHit(start, end, IGNORE_ID, RAY_MIN_LENGTH) == null;
	}

	/** True for the two NameIds whose blocking needs the second ray. */
	static boolean hasSecondRay(int nameId) {
		return nameId == NAME_ID_SEMATARIUX || nameId == NAME_ID_PADMARASHKA;
	}

	/** The link walk is for ground NPCs only. */
	@Override
	public boolean usesLinkWalk() {
		return npc == null || !npc.isFlying();
	}

	private static float distance(float[] a, float[] b) {
		float dx = b[0] - a[0];
		float dy = b[1] - a[1];
		float dz = b[2] - a[2];
		return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
	}
}
