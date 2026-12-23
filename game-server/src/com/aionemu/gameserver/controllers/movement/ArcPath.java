package com.aionemu.gameserver.controllers.movement;

import com.aionemu.gameserver.utils.PositionUtil;

/**
 * Path of a random walk stage that turns on an arc (movement mask 0xE4, bit 0x04 "arc_move"). The client does not turn on the spot: it starts
 * with the heading the clients have before the stage as tangent, walks a circle of radius r on the side where the goal lies, and leaves the
 * circle at the exit point T on the tangent that runs to the goal G. From T it walks straight on to G. The server computes the same path,
 * so the NPC position over time and the arrival time include the arc. Instances are immutable.
 *
 * <p>Drawings: x runs to the right, y up. F is the heading (here +x), L the left normal of F (here +y). The drawings are not to scale; each
 * character is a cell of 1/8 m horizontally and 1/4 m vertically, so a circle of radius 1 m looks round.
 * Symbols: P start, F heading, L left normal of F, n = +L or -L the normal towards the goal side, C centre of the circle (C = P + r n),
 * r radius, D = G - P, phi arc angle at C between the radii C-P and C-T, T exit point, S straight part from T to G.
 *
 * <p>Sketch 1, goal ahead and to the left (side +: n = +L). Legend: o circle, # walked arc from P to T, | radius C-P (= r n),
 * + radius C-T, / straight part T-G (length S), : D from P to G (dotted), F heading, n normal.
 *
 * <pre>
 *                         /G
 *                        //
 *                       :/
 *                      :/
 *                     ::/
 *                    ::/
 *                  S:://
 *                  :: /
 *       ooooo     :: /
 *    oooo   oooo :: //
 *  oo           oo  /
 * oo      n    ::oo/
 * o       C   ::  o/
 * o       |+++++++/T
 * oo      |r:phi +/
 *  ooo    |:   ###
 *    ooooo--------------&gt;F
 *       P
 * </pre>
 *
 * <p>Sketch 2, goal behind (arc larger than 180 degrees, side +). The arc runs from P with tangent F, over the top past 180 degrees and ends at T.
 * The straight part from T to G is the line of -. Legend as in sketch 1.
 *
 * <pre>
 *                          T
 *     G          S------------#####
 *     -----------       ooo  +    ##
 *       :::::           o    +n    ##
 *            ::::::     o     C  phi#
 *                 ::::::oo    |r  ##
 *                      ::ooo: | ###
 *                          ooo------&gt;F
 *                           P
 * </pre>
 *
 * <p>Sketch 3, the vectors F, L, n, D and the choice of the side: goal G1 lies left of F, so n = +L; goal G2 lies right of F, so n = -L.
 * The rule is D.L &gt; 0 for the left side, otherwise the right side. D.F &gt; 0 means the goal is ahead (phi = 180 - alpha - beta), otherwise
 * behind (phi = 180 - alpha + beta).
 *
 * <pre>
 *                     G1
 *                    ::
 *                   ::
 *         ^L       ::
 *         |       ::
 *         |      ::
 *         |     ::
 *         |    ::
 *         |  n=+L
 *         |  ::
 *         | ::
 *         |:                F
 *         |-----------------&gt;
 *       P |::
 *         |  :::
 *         |    :::
 *         |       :::
 *         |          :::
 *         |            :::
 *         v-L             :::
 *                           ::G2
 * </pre>
 *
 * <p>Sketch 4, goal inside the unit circle. The unit circle (r = 1, dots) would pass the goal on the inside, so the radius shrinks to
 * r = 0.9 * |D|^2 / (2 n.D) = 0.9 * 0.34 / 1.0 = 0.306 m (rule: |D - r n| &lt; 1.001). The shrunk circle (o, centre C) passes through P,
 * and G (0.3, 0.5) lies just outside it, so l &gt; r and an arc exists. Legend: - is D, | and n the radius C-P.
 *
 * <pre>
 *               unit circle, r=1
 *           ................
 *        ....              ....
 *      ...                    ...
 *     ..                        ..
 *    ..                          ..
 *   ..                            ..
 *   .                              .
 *   .                              ..
 *   .                               .
 *   .                              .
 *   ..                             .
 *    ..         oooooooo          ..
 *     ..       oo      -G       ...
 *      ...     o    C --o   r=0.306
 *        ...   no   |-- o   ...
 *           ....ooo --ooo....
 *                .ooPo.
 * </pre>
 *
 * <p>Formulas (angles in degrees, h = 3 * heading):
 *
 * <pre>
 *   F = (cos h, sin h),  L = (-sin h, cos h)
 *   D = G - P,  side = +1 if D.L &gt; 0, else -1,  n = side * L
 *   r = 1 m;  if |D - r n| &lt; 1.001 then r = 0.9 * |D|^2 / (2 n.D)
 *   C = P + r n,  Gc = G - C,  l = |Gc|  (no arc if l &lt;= r)
 *   alpha = acos(r / l)          angle between Gc and the tangent point
 *   beta  = acos(Gc.n / l)       angle between Gc and n
 *   phi = 180 - alpha - beta     if D.F &gt; 0 (goal ahead)
 *   phi = 180 - alpha + beta     otherwise (goal behind)
 *   S = sqrt(l^2 - r^2),  arc length = r * phi (phi in rad),  total = arc + S
 *   T = P + r sin(phi) F + r (1 - cos(phi)) n   (T - C perpendicular to G - T)
 * </pre>
 */
public final class ArcPath {

	/** Radius of the circle in metres, used unless the goal lies close to the circle. */
	private static final double RADIUS = 1.0;
	/**
	 * A goal closer than this to the circle (|D - r n|) shrinks the radius so that the circle passes through the goal. The shrunk radius is never larger
	 * than RADIUS.
	 */
	private static final double RADIUS_SHRINK_LIMIT = 1.001;
	/** Factor that keeps the goal just outside the shrunk circle, so the straight part stays longer than zero. */
	private static final double RADIUS_SHRINK_FACTOR = 0.9;
	/** Squared distance from start to goal below which no arc is walked. */
	private static final double MIN_DISTANCE_SQUARED = 1e-4;
	/** Projection of D on n below which the circle cannot reach the goal side (the goal lies on the heading line). */
	private static final double MIN_NORMAL_PROJECTION = 1e-6;
	private static final double DEBUG_ANGLE_STEP = Math.toRadians(10);

	private final double startX;
	private final double startY;
	private final double startZ;
	private final double goalX;
	private final double goalY;
	private final double goalZ;
	private final double radius;
	private final double centerX;
	private final double centerY;
	private final double arcAngle;
	private final double arcLength;
	private final double straightLength;
	private final double exitX;
	private final double exitY;
	private final double normalX;
	private final double normalY;
	private final double facingX;
	private final double facingY;

	private ArcPath(double[] start, double[] goal, double radius, double[] center, double arcAngle, double straightLength, double[] exit,
			double[] normal, double[] facing) {
		this.startX = start[0];
		this.startY = start[1];
		this.startZ = start[2];
		this.goalX = goal[0];
		this.goalY = goal[1];
		this.goalZ = goal[2];
		this.radius = radius;
		this.centerX = center[0];
		this.centerY = center[1];
		this.arcAngle = arcAngle;
		this.arcLength = radius * arcAngle;
		this.straightLength = straightLength;
		this.exitX = exit[0];
		this.exitY = exit[1];
		this.normalX = normal[0];
		this.normalY = normal[1];
		this.facingX = facing[0];
		this.facingY = facing[1];
	}

	/**
	 * Plans the arc from the start position to the goal, starting with the heading {@code headingUnits}. The arc lies on the side of the goal.
	 *
	 * @param start        start position {x, y, z} of the NPC
	 * @param headingUnits heading before the stage (0 to 119)
	 * @param goal         goal position {x, y, z} of the stage
	 * @return the planned arc, or null when the goal is at the start, lies on the heading line behind or inside the circle, or no arc exists
	 */
	public static ArcPath planOrNull(float[] start, int headingUnits, float[] goal) {
		double dx = goal[0] - start[0];
		double dy = goal[1] - start[1];
		double distanceSquared = dx * dx + dy * dy;
		if (distanceSquared < MIN_DISTANCE_SQUARED) {
			return null;
		}
		double theta = Math.toRadians(PositionUtil.convertHeadingToAngle((byte) headingUnits));
		double facingX = Math.cos(theta);
		double facingY = Math.sin(theta);
		double leftX = -facingY;
		double leftY = facingX;
		double side = dx * leftX + dy * leftY > 0 ? 1 : -1;
		double normalX = side * leftX;
		double normalY = side * leftY;
		double normalProjection = dx * normalX + dy * normalY;
		if (normalProjection < MIN_NORMAL_PROJECTION) {
			return null;
		}
		double radius = RADIUS;
		if (Math.hypot(dx - radius * normalX, dy - radius * normalY) < RADIUS_SHRINK_LIMIT) {
			radius = Math.min(RADIUS, RADIUS_SHRINK_FACTOR * distanceSquared / (2 * normalProjection));
		}
		double centerX = start[0] + radius * normalX;
		double centerY = start[1] + radius * normalY;
		double goalFromCenterX = goal[0] - centerX;
		double goalFromCenterY = goal[1] - centerY;
		double centerToGoal = Math.hypot(goalFromCenterX, goalFromCenterY);
		if (centerToGoal <= radius) {
			return null;
		}
		double alpha = Math.acos(radius / centerToGoal);
		double beta = Math.acos(Math.clamp((goalFromCenterX * normalX + goalFromCenterY * normalY) / centerToGoal, -1, 1));
		boolean goalAhead = dx * facingX + dy * facingY > 0;
		double arcAngle = goalAhead ? Math.PI - alpha - beta : Math.PI - alpha + beta;
		if (Double.isNaN(arcAngle) || arcAngle < 0) {
			return null;
		}
		double straightLength = Math.sqrt(centerToGoal * centerToGoal - radius * radius);
		double sinArc = Math.sin(arcAngle);
		double cosArc = Math.cos(arcAngle);
		double exitX = start[0] + radius * sinArc * facingX + radius * (1 - cosArc) * normalX;
		double exitY = start[1] + radius * sinArc * facingY + radius * (1 - cosArc) * normalY;
		return new ArcPath(new double[] { start[0], start[1], start[2] }, new double[] { goal[0], goal[1], goal[2] }, radius,
				new double[] { centerX, centerY }, arcAngle, straightLength, new double[] { exitX, exitY }, new double[] { normalX, normalY },
				new double[] { facingX, facingY });
	}

	/** Length of the whole path in metres: the arc plus the straight part. */
	public double totalLength() {
		return arcLength + straightLength;
	}

	/** Vertices for drawing the arc, its tangent exit and the straight segment to the goal. */
	float[][] debugVertices() {
		if (arcLength == 0) {
			return new float[][]{positionAt(0), positionAt(totalLength())};
		}
		int segments = (int) Math.ceil(arcAngle / DEBUG_ANGLE_STEP);
		float[][] points = new float[segments + 2][];
		for (int i = 0; i <= segments; i++) {
			points[i] = positionAt(arcLength * i / segments);
		}
		points[segments + 1] = positionAt(totalLength());
		return points;
	}

	/**
	 * Position after the given length of the path. Up to the arc length it lies on the circle, after it on the straight line to the goal. The
	 * height is interpolated linearly over the path length. Lengths below zero give the start, lengths above the total length the goal.
	 *
	 * @param meters walked length in metres since the start of the path
	 * @return the position {x, y, z}, as a new array
	 */
	public float[] positionAt(double meters) {
		double total = totalLength();
		if (meters <= 0) {
			return new float[] { (float) startX, (float) startY, (float) startZ };
		}
		if (meters >= total) {
			return new float[] { (float) goalX, (float) goalY, (float) goalZ };
		}
		double x;
		double y;
		if (meters <= arcLength) {
			double angle = meters / radius;
			double sinAngle = Math.sin(angle);
			double cosAngle = Math.cos(angle);
			x = startX + radius * sinAngle * facingX + radius * (1 - cosAngle) * normalX;
			y = startY + radius * sinAngle * facingY + radius * (1 - cosAngle) * normalY;
		} else {
			double exitToGoalX = goalX - exitX;
			double exitToGoalY = goalY - exitY;
			double exitToGoal = Math.hypot(exitToGoalX, exitToGoalY);
			double along = meters - arcLength;
			x = exitToGoal > 0 ? exitX + exitToGoalX / exitToGoal * along : exitX;
			y = exitToGoal > 0 ? exitY + exitToGoalY / exitToGoal * along : exitY;
		}
		double z = startZ + (goalZ - startZ) * (meters / total);
		return new float[] { (float) x, (float) y, (float) z };
	}
}
