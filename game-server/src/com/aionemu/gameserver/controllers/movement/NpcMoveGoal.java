package com.aionemu.gameserver.controllers.movement;

import com.aionemu.gameserver.configs.main.GeoDataConfig;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.world.geo.GeoService;

final class NpcMoveGoal {

	private static final float MOVE_OFFSET = 0.05f;
	private static final int MAX_GEO_POINT_DISTANCE = 5;

	private final Npc owner;

	private Destination destination = Destination.TARGET_OBJECT;

	private float pointX;
	private float pointY;
	private float pointZ;
	private boolean nextPointFromGeo;

	NpcMoveGoal(Npc owner) {
		this.owner = owner;
	}

	Destination destination() {
		return destination;
	}

	void setDestination(Destination destination) {
		this.destination = destination;
	}

	float pointX() {
		return pointX;
	}

	float pointY() {
		return pointY;
	}

	float pointZ() {
		return pointZ;
	}

	void setPoint(float x, float y, float z) {
		pointX = x;
		pointY = y;
		pointZ = z;
	}

	void setPointXY(float x, float y) {
		pointX = x;
		pointY = y;
	}

	void setPointZ(float z) {
		pointZ = z;
	}

	boolean isPoint(float x, float y, float z) {
		return pointX == x && pointY == y && pointZ == z;
	}

	void resetPoint() {
		pointX = 0;
		pointY = 0;
		pointZ = 0;
		nextPointFromGeo = false;
	}

	boolean isReachedPoint() {
		float[] position = owner.getCoordinates();
		return isOnPoint(owner.isFlying(), position[0], position[1], position[2], pointX, pointY, pointZ);
	}

	/**
	 * Whether the position is on the point horizontally, within {@link #MOVE_OFFSET}. The height is not compared: steps put the NPC on the ground,
	 * which may lie above or below the stored height of the point, and a step can only make progress horizontally.
	 */
	static boolean isHorizontallyOnPoint(float x, float y, float pointX, float pointY) {
		float dx = x - pointX;
		float dy = y - pointY;
		return dx * dx + dy * dy <= MOVE_OFFSET * MOVE_OFFSET;
	}

	/**
	 * A flying NPC must also be at the height of the point: it moves in all three axes.
	 */
	static boolean isOnPoint(boolean flying, float x, float y, float z, float pointX, float pointY, float pointZ) {
		return isHorizontallyOnPoint(x, y, pointX, pointY) && (!flying || Math.abs(z - pointZ) <= MOVE_OFFSET);
	}

	/**
	 * Sets the goal of the destination. For a target object the goal is the target's position, or a ground point towards it in geo mode.
	 * A point or a forced point keeps its goal. Returns false when the target object is missing, so the NPC does not move.
	 * With navigation the goal of a target object is always the target's position: the navigator puts it on the ground itself.
	 */
	boolean prepare(boolean useNavigation) {
		if (destination == Destination.TARGET_OBJECT) {
			VisibleObject target = owner.getChaseTarget();
			if (target == null) {
				return false;
			}
			if (!PositionUtil.isInRange(target, pointX, pointY, pointZ, CreatureMoveController.MOVE_CHECK_OFFSET)) {
				if (!useNavigation && GeoDataConfig.MODE == GeoDataConfig.Mode.ON && !owner.isInFlyingState() && target instanceof Creature creature && (nextPointFromGeo || (nextPointFromGeo = !isOnGround(creature)))) {
					if (trySetValidGeoPoint(target.getX(), target.getY()) && nextPointFromGeo) {
						nextPointFromGeo = !isOnGround(creature);
					}
				} else {
					pointX = target.getX();
					pointY = target.getY();
					pointZ = target.getZ();
				}
			}
		}
		return true;
	}

	private boolean isOnGround(Creature creature) {
		return !creature.isFlying() && !creature.getMoveController().isJumping() && (creature.getMoveController().getMovementMask() & MovementMask.FALL) == 0;
	}

	/**
	 * Sets pointX, pointY and pointZ to valid geo coordinates near or at given position. Tries to detect and stop at cliffs or steep hills.
	 *
	 * @return True if new geo point was set, false if old one was kept (either because it's still valid or needs to be rechecked at the next interval).
	 */
	private boolean trySetValidGeoPoint(float targetX, float targetY) {
		if (pointX == 0 && pointY == 0 && pointZ == 0) {
			pointX = owner.getX();
			pointY = owner.getY();
			pointZ = owner.getZ();
			owner.getGameStats().setNextGeoZUpdate(0);
		}
		long nowMillis = System.currentTimeMillis();
		if (nowMillis < owner.getGameStats().getNextGeoZUpdate()) {
			return false;
		}
		float distance2D = (float) PositionUtil.getDistance(pointX, pointY, targetX, targetY);
		if (distance2D < CreatureMoveController.MOVE_CHECK_OFFSET) {
			return false; // no need to recalculate
		}
		if (distance2D > MAX_GEO_POINT_DISTANCE) {
			double angleRadians = Math.toRadians(PositionUtil.calculateAngleFrom(pointX, pointY, targetX, targetY));
			targetX = pointX + (float) (Math.cos(angleRadians) * MAX_GEO_POINT_DISTANCE);
			targetY = pointY + (float) (Math.sin(angleRadians) * MAX_GEO_POINT_DISTANCE);
			distance2D = MAX_GEO_POINT_DISTANCE;
		}
		float maxZDiff = distance2D + CreatureMoveController.MOVE_CHECK_OFFSET;
		float geoZ = GeoService.getInstance().getZ(owner.getWorldId(), targetX, targetY, pointZ + maxZDiff, pointZ - maxZDiff, owner.getInstanceId());
		if (Float.isNaN(geoZ)) {
			owner.getGameStats().setNextGeoZUpdate(nowMillis + 1000);
			return false;
		}
		pointX = targetX;
		pointY = targetY;
		pointZ = geoZ;
		owner.getGameStats().setNextGeoZUpdate(nowMillis + 500);
		return true;
	}
}
