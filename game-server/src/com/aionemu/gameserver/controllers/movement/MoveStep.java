package com.aionemu.gameserver.controllers.movement;

/**
 * One step of an NPC walk: a straight line from the start position to the end position, walked during {@code durationMs} from
 * {@code startMs}, or an arc followed by the straight line when an {@link ArcPath} is given. While the step runs, the stored position of the NPC
 * is the end of the step. The server computes where the NPC is at a given time with {@link #coordinateAt} and {@link #positionAt}: on the line
 * (or the arc) until the due time, and after it the NPC walks on towards the look point with its movement speed. Instances are immutable: all
 * arrays are copied on the way in and on the way out.
 */
public final class MoveStep {

	private static final float MILLIS_TO_SECONDS = 0.001f;
	/**
	 * Longest duration of a short combat step in milliseconds: one step period of the navigator (see {@link NpcNavigator#STEP_FACTOR}), plus 1 ms
	 * for the rounding up of the duration to whole milliseconds.
	 */
	private static final int SHORT_STEP_MAX_MS = Math.round(NpcNavigator.STEP_FACTOR * 1000) + 1;

	private final float[] start;
	private final float[] end;
	private final float[] look;
	private final byte heading;
	private final byte mask;
	private final long startMs;
	private final int durationMs;
	private final float speed;
	/** Velocity on the step in metres per second for each axis: (end - start) / duration. Zero for a step without duration. */
	private final float[] velocity = new float[3];
	/** Distance from the end position to the look point in metres. */
	private final float lookDistance;
	/** Arc of the step, or null for a straight step. On an arc step the position up to the due time is taken from the arc. */
	private final ArcPath arc;
	/** Length in metres already walked on the arc when this step starts; 0 for a step that starts at the arc start. */
	private final double arcStartMeters;

	/**
	 * A straight step, see {@link #MoveStep(float[], float[], float[], byte, byte, long, int, float, ArcPath)}.
	 */
	public MoveStep(float[] start, float[] end, float[] look, byte heading, byte mask, long startMs, int durationMs, float speed) {
		this(start, end, look, heading, mask, startMs, durationMs, speed, null);
	}

	/**
	 * @param start      position at the start of the step {x, y, z}
	 * @param end        position at the end of the step {x, y, z}
	 * @param look       look point that is sent with the step {x, y, z}
	 * @param heading     heading of the step
	 * @param mask       movement mask that is sent with the step
	 * @param startMs    time at which the step starts, in milliseconds
	 * @param durationMs length of the step in milliseconds
	 * @param speed      movement speed of the NPC in metres per second, used after the due time
	 * @param arc        arc from start to end walked before the straight line, or null for a straight step. The caller computes the duration of an
	 *                   arc step from {@link ArcPath#totalLength()} and the speed. The end must be the end of the arc.
	 */
	public MoveStep(float[] start, float[] end, float[] look, byte heading, byte mask, long startMs, int durationMs, float speed, ArcPath arc) {
		this(start, end, look, heading, mask, startMs, durationMs, speed, arc, 0d);
	}

	/**
	 * @param arcStartMeters length already walked on the arc when the step starts, see {@link #atSpeedFrom}; 0 for the start of the arc
	 */
	private MoveStep(float[] start, float[] end, float[] look, byte heading, byte mask, long startMs, int durationMs, float speed, ArcPath arc,
			double arcStartMeters) {
		this.start = start.clone();
		this.end = end.clone();
		this.look = look.clone();
		this.heading = heading;
		this.mask = mask;
		this.startMs = startMs;
		this.durationMs = durationMs;
		this.speed = speed;
		this.arc = arc;
		this.arcStartMeters = arcStartMeters;
		for (int axis = 0; axis < 3; axis++) {
			velocity[axis] = durationMs > 0 ? (end[axis] - start[axis]) / (durationMs * MILLIS_TO_SECONDS) : 0f;
		}
		float dx = look[0] - end[0];
		float dy = look[1] - end[1];
		float dz = look[2] - end[2];
		lookDistance = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
	}

	/**
	 * One coordinate of the current position at the given time. Up to the
	 * start time it is the start position. Up to the due time it is the point on the step line: the end position minus the velocity times
	 * the time that is left. After the due time the NPC keeps walking from the end position towards the look point with its movement speed,
	 * and stops at the look point.
	 *
	 * @param nowMs the time in milliseconds
	 * @param axis  0 for x, 1 for y, 2 for z
	 */
	public float coordinateAt(long nowMs, int axis) {
		if (nowMs <= startMs) {
			return start[axis];
		}
		long dueMs = dueMs();
		if (nowMs <= dueMs) {
			if (arc != null) {
				return arcPositionAt(nowMs)[axis];
			}
			return end[axis] - (dueMs - nowMs) * MILLIS_TO_SECONDS * velocity[axis];
		}
		if (lookDistance <= 0f || speed <= 0f) {
			return end[axis];
		}
		float scale = speed / lookDistance;
		float seconds = (nowMs - dueMs) * MILLIS_TO_SECONDS;
		float walkedX = (look[0] - end[0]) * scale * seconds;
		float walkedY = (look[1] - end[1]) * scale * seconds;
		float walkedZ = (look[2] - end[2]) * scale * seconds;
		if (walkedX * walkedX + walkedY * walkedY + walkedZ * walkedZ > lookDistance * lookDistance) {
			return look[axis];
		}
		return end[axis] + (look[axis] - end[axis]) * scale * seconds;
	}

	/**
	 * Current position at the given time, see {@link #coordinateAt}.
	 *
	 * @param nowMs the time in milliseconds
	 * @return the position {x, y, z}, as a new array
	 */
	public float[] positionAt(long nowMs) {
		if (arc != null && nowMs > startMs && nowMs <= dueMs()) {
			return arcPositionAt(nowMs);
		}
		return new float[] { coordinateAt(nowMs, 0), coordinateAt(nowMs, 1), coordinateAt(nowMs, 2) };
	}

	private float[] arcPositionAt(long nowMs) {
		return arc.positionAt(arcStartMeters + speed * (nowMs - startMs) * MILLIS_TO_SECONDS);
	}

	ArcPath arc() {
		return arc;
	}

	/** Time at which the step is due: the start time plus the duration, in milliseconds. */
	public long dueMs() {
		return startMs + durationMs;
	}

	/**
	 * Whether the step is a long step: the way home or a walk stage, which lasts longer than one step period. A short combat step (one step period) keeps
	 * its due time when the speed changes, see {@link #atSpeedFrom}.
	 */
	boolean isLong() {
		return durationMs > SHORT_STEP_MAX_MS;
	}

	/**
	 * The same step from the given time on at a new movement speed. Used for a long step whose speed changes while it runs (slow, snare, haste, or an
	 * end of one). The distance up to that time stays as it was walked at the old speed. The rest of the way is walked at the new speed, so the due time
	 * moves to the new value. The end, the look point, the heading and the mask stay. The new step starts at the position of this step at that time, so the
	 * position does not jump. Along an arc the new step continues the same arc at the length already walked.
	 *
	 * <p>This step is returned unchanged when it is not long (a short combat step keeps its end time), when the new speed is not positive (the NPC cannot
	 * walk on, so no due time exists) or when the step is already due.
	 *
	 * @param nowMs    time of the speed change in milliseconds
	 * @param newSpeed the new movement speed of the NPC in metres per second
	 * @return the step with the new speed, or this step
	 */
	MoveStep atSpeedFrom(long nowMs, float newSpeed) {
		if (!isLong() || newSpeed <= 0f) {
			return this;
		}
		long fromMs = Math.max(nowMs, startMs);
		if (fromMs >= dueMs()) {
			return this;
		}
		float[] from = positionAt(fromMs);
		double arcWalked = 0d;
		double remainingMeters;
		if (arc != null) {
			arcWalked = arcStartMeters + speed * (fromMs - startMs) * MILLIS_TO_SECONDS;
			remainingMeters = arc.totalLength() - arcWalked;
		} else {
			remainingMeters = distanceBetween(from, end);
		}
		int remainingMs = Math.max(1, (int) Math.ceil(remainingMeters / newSpeed * 1000));
		return new MoveStep(from, end, look, heading, mask, fromMs, remainingMs, newSpeed, arc, arcWalked);
	}

	private static double distanceBetween(float[] a, float[] b) {
		double dx = b[0] - a[0];
		double dy = b[1] - a[1];
		double dz = b[2] - a[2];
		return Math.sqrt(dx * dx + dy * dy + dz * dz);
	}

	/** End position {x, y, z} of the step, as a new array. */
	public float[] end() {
		return end.clone();
	}

	/** Whether the given point is exactly the end position of this step. */
	public boolean endsAt(float x, float y, float z) {
		return end[0] == x && end[1] == y && end[2] == z;
	}

	/** Look point {x, y, z} of the step, as a new array. */
	public float[] look() {
		return look.clone();
	}

	public byte heading() {
		return heading;
	}

	public byte mask() {
		return mask;
	}
}
