package com.aionemu.gameserver.utils;

import com.aionemu.gameserver.controllers.movement.CreatureMoveController;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.HouseObject;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.geometry.Point3D;
import com.aionemu.gameserver.model.templates.world.WorldMapTemplate;
import com.aionemu.gameserver.model.templates.zone.Point2D;
import com.aionemu.gameserver.skillengine.properties.AreaDirections;

/**
 * Class with basic positional calculations.<br>
 * Thanks to:
 * <ul>
 * <li>http://geom-java.sourceforge.net/</li>
 * <li>http://local.wasp.uwa.edu.au/~pbourke/geometry/pointline/DistancePoint.java</li>
 * </ul>
 *
 * @author Disturbing, SoulKeeper, ATracer, Wakizashi, Neon
 */
public class PositionUtil {

	private static final float MAX_ANGLE_DIFF = 90f;
	private static final long MAX_ATTACK_MOVEMENT_MILLIS = 1000;
	public static final int HEADING_STEPS_PER_TURN = 120;
	private static final int MAX_FLIGHT_MILLIS = 10_000;

	/**
	 * @return True if the object is behind the target.
	 */
	public static boolean isBehind(VisibleObject object, VisibleObject target) {
		return isBehind(object, target, MAX_ANGLE_DIFF);
	}

	/**
	 * @return True if the object is behind the target inside maxAngleDiff (e.g. ±90 degrees, meaning effective 180 degree coverage).
	 */
	public static boolean isBehind(VisibleObject object, VisibleObject target, float maxAngleDiff) {
		float angle1 = calculateAngleFrom(object, target);
		float angle2 = convertHeadingToAngle(target.getHeading());
		return checkAngleDiff(angle1, angle2, maxAngleDiff);
	}

	/**
	 * @return True if the object is in front of the target.
	 */
	public static boolean isInFrontOf(VisibleObject object, VisibleObject target) {
		return isInFrontOf(object, target, MAX_ANGLE_DIFF);
	}

	/**
	 * @return True if the object is in front of the target inside maxAngleDiff (e.g. ±90 degrees, meaning effective 180 degree coverage).
	 */
	public static boolean isInFrontOf(VisibleObject object, VisibleObject target, float maxAngleDiff) {
		if (maxAngleDiff >= 180) {
			return true;
		}
		float angle1 = calculateAngleFrom(target, object);
		float angle2 = convertHeadingToAngle(target.getHeading());
		return checkAngleDiff(angle1, angle2, maxAngleDiff);
	}

	/**
	 * @return True if both angles are within ±maxAngleDiff degrees of each other. The shortest distance between both angles will be checked, so the
	 * effective difference between 345° and 5° will be 20 degrees instead of 340.
	 */
	private static boolean checkAngleDiff(float angle1, float angle2, float maxAngleDiff) {
		float angleDiff = Math.abs(angle1 - angle2);
		if (angleDiff > 180)
			angleDiff -= 360;
		return Math.abs(angleDiff) <= maxAngleDiff;
	}

	/**
	 * Calculates the angle where the target is located, relative to object's heading.<br>
	 * 0 degrees means directly looking at target and ±180 degrees means target stands behind object
	 *
	 * <pre>
	 *       0 (head view)
	 *  -90     90
	 *      ±180  (back)
	 * </pre>
	 */
	public static float calculateAngleTowards(VisibleObject object, VisibleObject target) {
		return calculateAngleTowards(object.getX(), object.getY(), object.getHeading(), target.getX(), target.getY());
	}

	/**
	 * @see #calculateAngleTowards(VisibleObject, VisibleObject)
	 */
	public static float calculateAngleTowards(float x, float y, byte heading, float targetX, float targetY) {
		float angle1 = convertHeadingToAngle(heading);
		float angle2 = calculateAngleFrom(x, y, targetX, targetY);
		float angleDiff = angle1 - angle2;
		if (angleDiff < -180)
			angleDiff += 360;
		else if (angleDiff > 180)
			angleDiff -= 360;
		return angleDiff;
	}

	/**
	 * Get an angle between the line defined by two points and the horizontal axis
	 */
	public static float calculateAngleFrom(float obj1X, float obj1Y, float obj2X, float obj2Y) {
		float angleTarget = (float) Math.toDegrees(Math.atan2(obj2Y - obj1Y, obj2X - obj1X));
		return normalizeAngle(angleTarget);
	}

	/**
	 * Get an angle between the line defined by two objects and the horizontal axis
	 */
	public static float calculateAngleFrom(VisibleObject obj1, VisibleObject obj2) {
		return calculateAngleFrom(obj1.getX(), obj1.getY(), obj2.getX(), obj2.getY());
	}

	/**
	 * @return Angle in degrees
	 */
	public static float convertHeadingToAngle(byte clientHeading) {
		return normalizeAngle(clientHeading * 3f);
	}

	/**
	 * @param float - angle in degrees
	 */
	public static byte convertAngleToHeading(float angle) {
		return (byte) (angle / 3);
	}

	/**
	 * @return The heading for the specified x and y coordinates
	 * to look towards the specified x2 and y2 coordinates.
	 */
	public static byte getHeadingTowards(float x, float y, float x2, float y2) {
		return convertAngleToHeading(calculateAngleFrom(x, y, x2, y2));
	}

	/**
	 * @return The heading for obj1 to look towards the specified x and y coordinates.
	 */
	public static byte getHeadingTowards(VisibleObject obj1, float x, float y) {
		return getHeadingTowards(obj1.getX(), obj1.getY(), x, y);
	}

	/**
	 * @return The heading for obj1 to look towards obj2.
	 */
	public static byte getHeadingTowards(VisibleObject obj1, VisibleObject obj2) {
		return getHeadingTowards(obj1, obj2.getX(), obj2.getY());
	}

	/**
	 * Smallest difference between two headings, measured the short way round the circle: 0 to 60 steps.
	 *
	 * @return the difference in heading steps
	 */
	public static int getHeadingStepDifference(int heading1, int heading2) {
		int difference = Math.abs(heading1 - heading2) % HEADING_STEPS_PER_TURN;
		if (difference > HEADING_STEPS_PER_TURN / 2) {
			difference = HEADING_STEPS_PER_TURN - difference;
		}
		return difference;
	}

	public static float getDirectionalBound(VisibleObject object1, VisibleObject object2, boolean inverseTarget) {
		float angle = 90 - (inverseTarget ? calculateAngleTowards(object2, object1) : calculateAngleTowards(object1, object2));
		double radians = Math.toRadians(angle);
		float object1X = object1.getX();
		float object1Y = object1.getY();
		float object2X = object2.getX();
		float object2Y = object2.getY();
		float x1 = (float) (object1X + object1.getObjectTemplate().getBoundRadius().getSide() * Math.cos(radians));
		float y1 = (float) (object1Y + object1.getObjectTemplate().getBoundRadius().getFront() * Math.sin(radians));
		float x2 = (float) (object2X + object2.getObjectTemplate().getBoundRadius().getSide() * Math.cos(Math.PI + radians));
		float y2 = (float) (object2Y + object2.getObjectTemplate().getBoundRadius().getFront() * Math.sin(Math.PI + radians));
		float bound1 = (float) getDistance(object1X, object1Y, x1, y1);
		float bound2 = (float) getDistance(object2X, object2Y, x2, y2);
		return bound1 - bound2;
	}

	public static float getDirectionalBound(VisibleObject object1, VisibleObject object2) {
		return getDirectionalBound(object1, object2, false);
	}

	/**
	 * @return The bound radius of the object that counts for reach: the larger of its front and side radius.
	 */
	public static float getBoundRadius(VisibleObject object) {
		return object.getObjectTemplate().getBoundRadius().getMaxOfFrontAndSide();
	}

	/**
	 * @return The distance between two points (2D coordinates)
	 */
	public static double getDistance(float x1, float y1, float x2, float y2) {
		float dx = x2 - x1;
		float dy = y2 - y1;

		return Math.sqrt(dx * dx + dy * dy);
	}

	/**
	 * @param point1 first point
	 * @param point2 second point
	 * @return distance between points
	 */
	public static double getDistance(Point3D point1, Point3D point2) {
		if (point1 == null || point2 == null)
			return 0;

		return getDistance(point1.getX(), point1.getY(), point1.getZ(), point2.getX(), point2.getY(), point2.getZ());
	}

	public static double getDistance(VisibleObject object, float x, float y, float z) {
		float[] coordinates = object.getCoordinates();
		return getDistance(coordinates[0], coordinates[1], coordinates[2], x, y, z);
	}

	public static double getDistance(VisibleObject object, VisibleObject object2) {
		return getDistance(object, object2, true);
	}

	/**
	 * @return The distance between two objects. If centerToCenter is false, the dimensions of both objects are considered (distance between
	 * both objects bound radius instead of the center).
	 */
	public static double getDistance(VisibleObject object, VisibleObject object2, boolean centerToCenter) {
		float[] coordinates = object.getCoordinates();
		float[] coordinates2 = object2.getCoordinates();
		double distance = getDistance(coordinates[0], coordinates[1], coordinates[2], coordinates2[0], coordinates2[1], coordinates2[2]);
		if (!centerToCenter) {
			distance -= getBoundRadius(object);
			distance -= getBoundRadius(object2);
			if (distance < 0)
				distance = 0;
		}
		return distance;
	}

	/**
	 * @return The distance between two points (3D coordinates)
	 */
	public static double getDistance(float x1, float y1, float z1, float x2, float y2, float z2) {
		float dx = x1 - x2;
		float dy = y1 - y2;
		float dz = z1 - z2;

		// We should avoid Math.pow or Math.hypot due to performance reasons
		return Math.sqrt(dx * dx + dy * dy + dz * dz);
	}

	/**
	 * @return True if two visible objects are within the given range of each other.
	 */
	public static boolean isInRange(VisibleObject object, VisibleObject object2, float range) {
		return isInRange(object, object2, range, true);
	}

	/**
	 * @return True if objects are in the given range of each other. If centerToCenter is false, the dimensions of both objects are considered (distance
	 * between both objects bound radius instead of the center).
	 */
	public static boolean isInRange(VisibleObject object, VisibleObject object2, float range, boolean centerToCenter) {
		if (object.getWorldId() != object2.getWorldId() || object.getInstanceId() != object2.getInstanceId())
			return false;
		if (!centerToCenter) {
			range += getBoundRadius(object);
			range += getBoundRadius(object2);
		}
		float[] coordinates = object.getCoordinates();
		float[] coordinates2 = object2.getCoordinates();
		return isInRange(coordinates[0], coordinates[1], coordinates[2], coordinates2[0], coordinates2[1], coordinates2[2], range);
	}

	/**
	 * @return True if the other object is within the range plus the NPC's own bounds (see the factor variant).
	 */
	public static boolean isInRangeWithOwnBounds(VisibleObject npc, VisibleObject other, float range) {
		return isInRangeWithOwnBounds(npc, other, range, 1f);
	}

	/**
	 * The NPC's bound radius is added to the range before the factor is applied, so the factor scales the whole range.
	 * A range of 0 or less never matches, the bound radius doesn't change that.
	 *
	 * @return True if the other object is within factor * (range + bound) of the NPC.
	 */
	public static boolean isInRangeWithOwnBounds(VisibleObject npc, VisibleObject other, float range, float factor) {
		if (range <= 0)
			return false;
		return isInRange(npc, other, factor * (range + getBoundRadius(npc)));
	}

	public static boolean isInRange(VisibleObject obj, float x, float y, float z, float range) {
		float[] coordinates = obj.getCoordinates();
		return isInRange(coordinates[0], coordinates[1], coordinates[2], x, y, z, range);
	}

	public static boolean isInRange(float x1, float y1, float x2, float y2, float range) {
		float dx = x1 - x2;
		float dy = y1 - y2;
		return dx * dx + dy * dy < range * range;
	}

	public static boolean isInRange(float x1, float y1, float z1, float x2, float y2, float z2, float range) {
		float dx = x1 - x2;
		float dy = y1 - y2;
		float dz = z1 - z2;
		return dx * dx + dy * dy + dz * dz < range * range;
	}

	public static boolean isInRangeLimited(VisibleObject object1, VisibleObject object2, float minRange, float maxRange) {
		if (object1.getWorldId() != object2.getWorldId() || object1.getInstanceId() != object2.getInstanceId())
			return false;

		float[] coordinates1 = object1.getCoordinates();
		float[] coordinates2 = object2.getCoordinates();
		float dx = coordinates2[0] - coordinates1[0];
		float dy = coordinates2[1] - coordinates1[1];
		float dz = coordinates2[2] - coordinates1[2];
		float distSquared = dx * dx + dy * dy + dz * dz;
		return !(distSquared < minRange * minRange || distSquared > maxRange * maxRange);
	}

	public static boolean isInAttackRange(Creature attacker, Creature target, float range) {
		if (attacker == null || target == null)
			return false;
		long now = System.currentTimeMillis();
		range += getLegacyAttackerMovementAllowance(attacker, now);
		range += getLegacyTargetMovementAllowance(attacker, target, now);
		return isInRange(attacker, target, range, false);
	}

	private static float getLegacyAttackerMovementAllowance(Creature attacker, long now) {
		// an NPC's position is computed exactly from its running step (NpcMoveController), so a walking NPC needs no tolerance
		if (!attacker.getMoveController().isInMove() || attacker instanceof Npc)
			return 0;
		float offset = calculateMaxDistanceOffset(attacker, now);
		return attacker instanceof Player ? offset * 1.33f : offset;
	}

	private static float getLegacyTargetMovementAllowance(Creature attacker, Creature target, long now) {
		return target.getMoveController().isInMove() && !(attacker instanceof Npc) ? calculateMaxDistanceOffset(target, now) : 0;
	}

	/**
	 * @return Milliseconds a projectile at the given speed in meters per second flies from one creature to the other, centre to centre; 0 if the
	 * creatures are on different maps, at most 10 seconds
	 */
	public static int calculateFlightMillis(Creature from, Creature to, int ammoSpeed) {
		if (from.getWorldId() != to.getWorldId() || from.getInstanceId() != to.getInstanceId())
			return 0;
		return calculateFlightMillis(getDistance(from, to), ammoSpeed);
	}

	/**
	 * @return Milliseconds a projectile at the given speed in meters per second needs for the distance, at most 10 seconds
	 */
	public static int calculateFlightMillis(double distance, int ammoSpeed) {
		if (ammoSpeed <= 0)
			return 0;
		return (int) Math.min(MAX_FLIGHT_MILLIS, distance * 1000 / ammoSpeed);
	}

	public static float calculateMaxCoveredDistance(Creature creature, long movementDurationMillis) {
		if (movementDurationMillis <= 0)
			return 0;
		int metersPerSecondInThousands = creature.getGameStats().getMovementSpeed().getCurrent();
		return metersPerSecondInThousands * movementDurationMillis / 1_000_000f;
	}

	private static float calculateMaxDistanceOffset(Creature creature, long now) {
		float offset = CreatureMoveController.MOVE_CHECK_OFFSET;
		long lastMove = creature.getMoveController().getLastMoveUpdate();
		if (lastMove > 0) {
			long msSinceLastMove = Math.min(MAX_ATTACK_MOVEMENT_MILLIS, now - lastMove);
			offset += calculateMaxCoveredDistance(creature, msSinceLastMove);
		}
		return offset;
	}

	public static boolean isInTalkRange(Creature creature, Npc npc) {
		float range = npc.getObjectTemplate().getTalkDistance() + 1;
		return isInRange(npc, creature, range, false);
	}

	public static boolean isInTalkRange(Creature creature, HouseObject<?> houseObject) {
		float range = houseObject.getObjectTemplate().getTalkingDistance() + 1;
		return isInRange(houseObject, creature, range, false);
	}

	/**
	 * This method tests if {@code obj2} is within a cylinder, originating from {@code obj1} with the given {@code length}.
	 * Source: <a href="http://www.flipcode.com/archives/Fast_Point-In-Cylinder_Test.shtml">link</a>
	 */
	public static boolean isInsideAttackCylinder(VisibleObject obj1, VisibleObject obj2, float length, float radius, AreaDirections direction) {
		double radian = Math.toRadians(convertHeadingToAngle(obj1.getHeading()));
		if (direction == AreaDirections.BACK)
			radian += Math.PI;

		length += obj1.getObjectTemplate().getBoundRadius().getFront() + obj2.getObjectTemplate().getBoundRadius().getFront();
		radius += obj2.getObjectTemplate().getBoundRadius().getFront();

		float dx = (float) (Math.cos(radian) * length);
		float dy = (float) (Math.sin(radian) * length);

		float[] coordinates1 = obj1.getCoordinates();
		float[] coordinates2 = obj2.getCoordinates();
		float tdx = coordinates2[0] - coordinates1[0];
		float tdy = coordinates2[1] - coordinates1[1];
		float tdz = coordinates2[2] - coordinates1[2];
		float lengthSqr = length * length;

		float dot = tdx * dx + tdy * dy;
		if (dot < 0.0f || dot > lengthSqr)
			return false;

		// distance squared to the cylinder axis
		return (tdx * tdx + tdy * tdy + tdz * tdz) - (dot * dot / lengthSqr) <= (radius * radius);
	}

	/**
	 * @param sx1 segment x coord 1
	 * @param sy1 segment y coord 1
	 * @param sx2 segment x coord 2
	 * @param sy2 segment y coord 2
	 * @param px  point x coord
	 * @param py  point y coord
	 * @return closest point on segment to point
	 */
	public static Point2D getClosestPointOnSegment(float sx1, float sy1, float sx2, float sy2, float px, float py) {
		double xDelta = sx2 - sx1;
		double yDelta = sy2 - sy1;

		if ((xDelta == 0) && (yDelta == 0)) {
			throw new IllegalArgumentException("Segment start equals segment end");
		}

		double u = ((px - sx1) * xDelta + (py - sy1) * yDelta) / (xDelta * xDelta + yDelta * yDelta);

		Point2D closestPoint;
		if (u < 0) {
			closestPoint = new Point2D(sx1, sy1);
		} else if (u > 1) {
			closestPoint = new Point2D(sx2, sy2);
		} else {
			closestPoint = new Point2D((float) (sx1 + u * xDelta), (float) (sy1 + u * yDelta));
		}

		return closestPoint;
	}

	/**
	 * The map bounds check: x and y in [0, world size), maximum exclusive. The world
	 * size is the side length of the map in metres from its world map template. The reject test is written so that
	 * a NaN coordinate counts as inside. The height is not checked. A map without a template counts as unbounded.
	 *
	 * @return True if the point lies inside the map.
	 */
	public static boolean isInsideMap(int worldId, float x, float y) {
		WorldMapTemplate template = DataManager.WORLD_MAPS_DATA.getTemplate(worldId);
		if (template == null)
			return true;
		int worldSize = template.getWorldSize();
		return !(x < 0f || worldSize <= x || y < 0f || worldSize <= y);
	}

	/**
	 * @return True if the point has at least three components and its x, y and z are all finite.
	 */
	public static boolean isFinite(float[] point) {
		return point != null && point.length >= 3 && Float.isFinite(point[0]) && Float.isFinite(point[1]) && Float.isFinite(point[2]);
	}

	/**
	 * @return Normalized angle between 0 (inclusive) and 360 (exclusive) degrees.
	 */
	public static float normalizeAngle(float angle) {
		if (angle >= 360) {
			angle %= 360;
		} else if (angle < 0) {
			if (angle <= -360)
				angle %= 360;
			if (angle < 0)
				angle += 360;
		}
		return angle;
	}
}
