package com.aionemu.gameserver.controllers.movement;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.AISubState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.handler.TargetEventHandler;
import com.aionemu.gameserver.ai.manager.WalkManager;
import com.aionemu.gameserver.configs.main.AIConfig;
import com.aionemu.gameserver.configs.main.GeoDataConfig;
import com.aionemu.gameserver.configs.main.GeoDataConfig.Mode;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.model.geometry.Point3D;
import com.aionemu.gameserver.model.stats.calc.Stat2;
import com.aionemu.gameserver.model.templates.spawns.SpawnTemplate;
import com.aionemu.gameserver.model.templates.walker.RouteStep;
import com.aionemu.gameserver.model.templates.walker.WalkerRoute;
import com.aionemu.gameserver.model.templates.walker.WalkerRoute.LoopType;
import com.aionemu.gameserver.model.templates.zone.Point2D;
import com.aionemu.gameserver.network.aion.serverpackets.SM_MOVE;
import com.aionemu.gameserver.network.aion.serverpackets.SM_RENDER_PATH;
import com.aionemu.gameserver.spawnengine.WalkerFormator;
import com.aionemu.gameserver.spawnengine.WalkerGroup;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.world.World;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * @author ATracer
 */
public class NpcMoveController extends CreatureMoveController<Npc> {

	private static final Logger log = LoggerFactory.getLogger(NpcMoveController.class);
	private static final float MOVE_OFFSET = 0.05f;
	private static final int MAX_GEO_POINT_DISTANCE = 5;
	private static final int BACK_STEP_DISTANCE = 8;
	private static final int MAX_BACK_STEPS = 10;

	private Destination destination = Destination.TARGET_OBJECT;

	private float pointX;
	private float pointY;
	private float pointZ;
	private boolean nextPointFromGeo;
	private boolean isStop;

	private List<Point3D> lastSteps;

	private WalkerRoute walkerRoute;
	private RouteStep currentStep;

	public NpcMoveController(Npc owner) {
		super(owner);
	}

	private enum Destination {
		TARGET_OBJECT,
		POINT,
		FORCED_POINT
	}

	/**
	 * Move to current target
	 */
	public synchronized void moveToTargetObject() {
		if (setStarted(true)) {
			if (owner.getAi().isLogging()) {
				AILogger.moveinfo(owner, "MC: moveToTarget started");
			}
			destination = Destination.TARGET_OBJECT;
			updateLastMove();
			owner.getController().onStartMove();
		}
	}

	public synchronized boolean moveToPoint(float x, float y, float z) {
		if (isStarted() && destination != Destination.POINT)
			return false;
		boolean startedMoving = setStarted(true);
		if (!isStarted())
			return false;
		if (owner.getAi().isLogging()) {
			AILogger.moveinfo(owner, "MC: moveToPoint (startedMoving=" + startedMoving + ")");
		}
		destination = Destination.POINT;
		pointX = x;
		pointY = y;
		pointZ = z;
		updateLastMove();
		if (startedMoving)
			owner.getController().onStartMove();
		return true;
	}

	public synchronized void forcedMoveToPoint(float x, float y, float z) {
		if (setStarted(true)) {
			if (owner.getAi().isLogging()) {
				AILogger.moveinfo(owner, "MC: forcedMoveToPoint started");
			}
			destination = Destination.FORCED_POINT;
			pointX = x;
			pointY = y;
			pointZ = z;
			updateLastMove();
			owner.getController().onStartMove();
		}
	}

	public synchronized void moveToNextPoint() {
		if (setStarted(true)) {
			if (owner.getAi().isLogging()) {
				AILogger.moveinfo(owner, "MC: moveToNextPoint started");
			}
			destination = Destination.POINT;
			updateLastMove();
			if (owner.canPerformMove() && (pointX != 0 || pointY != 0)) {
				boolean samePoint = PositionUtil.isInRange(owner.getX(), owner.getY(), owner.getZ(), pointX, pointY, pointZ, 0.01f);
				byte newHeading = samePoint ? owner.getHeading() : PositionUtil.getHeadingTowards(owner.getX(), owner.getY(), pointX, pointY);
				int headingDiff = Math.abs(newHeading - owner.getHeading()) % 120;
				if (headingDiff > 60)
					headingDiff = 120 - headingDiff;
				heading = newHeading;
				owner.getPosition().setH(newHeading);
				targetDestX = pointX;
				targetDestY = pointY;
				targetDestZ = pointZ;
				if (owner.getAi().getSubState() == AISubState.WALK_PATH && currentStep != null) {
					boolean isContinue = currentStep.getRestTime() == 0 && !isStop;
					boolean isTurn = !samePoint && headingDiff > 4;
					movementMask = (byte) (MovementMask.NPC_BASE | (isContinue ? MovementMask.NPC_CONTINUE : 0) | (isTurn ? MovementMask.NPC_TURN : 0)
						| (owner.isFlying() ? MovementMask.GLIDE : 0));
				} else {
					movementMask = getMoveMask(false);
				}
				if (!samePoint)
					PacketSendUtility.broadcastPacket(owner, new SM_MOVE(owner));
			}
			owner.getController().onStartMove();
		}
	}

	@Override
	public synchronized void moveToDestination() {
		if (!isStarted())
			return;
		if (owner.getAi().isLogging()) {
			AILogger.moveinfo(owner, "moveToDestination destination: " + destination);
		}
		if (!canStartMove()) {
			abortMove();
			return;
		}
		if (!owner.canPerformMove()) {
			if (owner.getAi().isLogging()) {
				AILogger.moveinfo(owner, "moveToDestination can't perform move");
			}
			if (isInMove()) {
				setAndSendStopMove(owner);
				updateLastMove();
			}
			return;
		}
		if (!isInMove()) {
			updateLastMove();
			setAndSendStartMove(owner);
		}

		switch (destination) {
			case TARGET_OBJECT:
				VisibleObject target = owner.getTarget();// todo no target
				if (target == null)
					return;
				if (!PositionUtil.isInRange(target, pointX, pointY, pointZ, MOVE_CHECK_OFFSET)) {
					if (GeoDataConfig.MODE == Mode.ON && !owner.isInFlyingState() && target instanceof Creature creature && (nextPointFromGeo || (nextPointFromGeo = !isOnGround(creature)))) {
						if (trySetValidGeoPoint(target.getX(), target.getY()) && nextPointFromGeo)
							nextPointFromGeo = !isOnGround(creature);
					} else {
						pointX = target.getX();
						pointY = target.getY();
						pointZ = target.getZ();
					}
				}
				moveToLocation(pointX, pointY, pointZ);
				break;
			case POINT:
			case FORCED_POINT:
				moveToLocation(pointX, pointY, pointZ);
				break;
		}
		updateLastMove();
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
		if (nowMillis < owner.getGameStats().getNextGeoZUpdate())
			return false;
		float distance2D = (float) PositionUtil.getDistance(pointX, pointY, targetX, targetY);
		if (distance2D < MOVE_CHECK_OFFSET)
			return false; // no need to recalculate
		if (distance2D > MAX_GEO_POINT_DISTANCE) {
			double angleRadians = Math.toRadians(PositionUtil.calculateAngleFrom(pointX, pointY, targetX, targetY));
			targetX = pointX + (float) (Math.cos(angleRadians) * MAX_GEO_POINT_DISTANCE);
			targetY = pointY + (float) (Math.sin(angleRadians) * MAX_GEO_POINT_DISTANCE);
			distance2D = MAX_GEO_POINT_DISTANCE;
		}
		float maxZDiff = distance2D + MOVE_CHECK_OFFSET;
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

	private void moveToLocation(float targetX, float targetY, float targetZ) {
		float ownerX = owner.getX();
		float ownerY = owner.getY();
		float ownerZ = owner.getZ();

		if (owner.getAi().isLogging()) {
			AILogger.moveinfo(owner, "OLD targetDestX: " + targetDestX + " targetDestY: " + targetDestY + " targetDestZ " + targetDestZ);
		}

		// to prevent broken walkers in case of activating/deactivating zones
		if (targetX == 0 && targetY == 0) {
			targetX = owner.getSpawn().getX();
			targetY = owner.getSpawn().getY();
			targetZ = owner.getSpawn().getZ();
			clearBackSteps();
		} else if (owner.getAi().getState() == AIState.FIGHT || owner.getAi().getState() == AIState.FOLLOWING) {
			tryStoreStep();
		}

		boolean destinationChanged = targetX != targetDestX || targetY != targetDestY || targetZ != targetDestZ;
		if (targetX != targetDestX || targetY != targetDestY)
			heading = PositionUtil.getHeadingTowards(ownerX, ownerY, targetX, targetY);

		targetDestX = targetX;
		targetDestY = targetY;
		targetDestZ = targetZ;

		if (owner.getAi().isLogging()) {
			AILogger.moveinfo(owner, "ownerX=" + ownerX + " ownerY=" + ownerY + " ownerZ=" + ownerZ);
			AILogger.moveinfo(owner, "targetDestX: " + targetDestX + " targetDestY: " + targetDestY + " targetDestZ " + targetDestZ);
		}

		float currentSpeed = owner.getGameStats().getMovementSpeedFloat();
		float futureDistPassed = currentSpeed * (System.currentTimeMillis() - lastMoveUpdate) / 1000f;
		float dist = (float) PositionUtil.getDistance(ownerX, ownerY, ownerZ, targetX, targetY, targetZ);

		if (owner.getAi().isLogging()) {
			AILogger.moveinfo(owner, "futureDist: " + futureDistPassed + " dist: " + dist);
		}

		if (dist == 0) {
			if (owner.getAi().getState() == AIState.RETURNING) {
				if (owner.getAi().isLogging()) {
					AILogger.moveinfo(owner, "State RETURNING: abort move");
				}
				TargetEventHandler.onTargetReached((NpcAI) owner.getAi());
			}
			return;
		}

		if (futureDistPassed > dist) {
			futureDistPassed = dist;
		}

		float distFraction = futureDistPassed / dist;
		float newX = (targetDestX - ownerX) * distFraction + ownerX;
		float newY = (targetDestY - ownerY) * distFraction + ownerY;
		float newZ = (targetDestZ - ownerZ) * distFraction + ownerZ;
		boolean broadcastMove = destinationChanged;
		if (GeoDataConfig.MODE == Mode.ON && !owner.isFlying() && !owner.getSpawn().isAerialSpawn() && owner.getAi().getState() != AIState.RETURNING) {
			// fix Z if npc doesn't move to spawn point
			if (owner.getSpawn().getX() != targetDestX || owner.getSpawn().getY() != targetDestY || owner.getSpawn().getZ() != targetDestZ) {
				float maxStepZ = (float) PositionUtil.getDistance(ownerX, ownerY, newX, newY) + 0.5f;
				float geoZ = GeoService.getInstance().getZ(owner.getWorldId(), newX, newY, Math.max(ownerZ, newZ) + maxStepZ,
					Math.min(ownerZ, newZ) - Math.max(2f, maxStepZ), owner.getInstanceId());
				if (!Float.isNaN(geoZ)) {
					if (Math.abs(newZ - geoZ) > 1)
						broadcastMove = true;
					newZ = geoZ;
					float offset = getReachedPointOffset();
					boolean isXYDestinationReached = PositionUtil.isInRange(newX, newY, pointX, pointY, offset);
					if (isXYDestinationReached && !PositionUtil.isInRange(newX, newY, newZ, pointX, pointY, pointZ, offset))
						pointZ = newZ; // original pointZ is unreachable, override it so isReachedPoint() can return true
				}
			}
		}
		if (owner.getAi().isLogging()) {
			AILogger.moveinfo(owner, "newX=" + newX + " newY=" + newY + " newZ=" + newZ + " mask=" + movementMask);
		}

		World.getInstance().updatePosition(owner, newX, newY, newZ, heading, false);

		byte newMask = getMoveMask(destinationChanged);
		if (!destinationChanged && owner.getAi().getSubState() == AISubState.WALK_PATH && (movementMask & MovementMask.NPC_TURN) != 0)
			newMask = movementMask;
		if (movementMask != newMask || broadcastMove) {
			if (movementMask != newMask) {
				if (owner.getAi().isLogging()) {
					AILogger.moveinfo(owner, "oldMask=" + movementMask + " newMask=" + newMask);
				}
				movementMask = newMask;
			}
			PacketSendUtility.broadcastPacket(owner, new SM_MOVE(owner));
		}
	}

	private byte getMoveMask(boolean directionChanged) {
		if (directionChanged)
			return MovementMask.NPC_BASE;
		else if (owner.getAi().getState() == AIState.RETURNING)
			return (byte) (MovementMask.NPC_BASE | MovementMask.NPC_TURN);
		else if (owner.getAi().getState() == AIState.FOLLOWING)
			return (byte) (MovementMask.NPC_BASE | MovementMask.NPC_CONTINUE | MovementMask.NPC_TURN);

		byte mask = MovementMask.IMMEDIATE;
		if (owner.getAi().getSubState() == AISubState.WALK_PATH && currentStep != null && currentStep.getRestTime() == 0 && !isStop) {
			mask = (byte) (MovementMask.NPC_BASE | MovementMask.NPC_CONTINUE);
		} else {
			Stat2 stat = owner.getGameStats().getMovementSpeed();
			if (owner.isInState(CreatureState.WEAPON_EQUIPPED)) {
				mask = (byte) (MovementMask.NPC_BASE | (stat.getBonus() < 0 ? MovementMask.NPC_TURN : MovementMask.NPC_ARC));
			} else if (owner.isInState(CreatureState.WALK_MODE) || owner.isInState(CreatureState.ACTIVE)) {
				mask = (byte) (MovementMask.NPC_BASE | MovementMask.NPC_CONTINUE | (stat.getBonus() < 0 ? 0 : MovementMask.NPC_TURN));
			}
		}
		if (owner.isFlying())
			mask |= MovementMask.GLIDE;
		return mask;
	}

	@Override
	public boolean canStartMove() {
		return super.canStartMove() && owner.getAi().getState() != AIState.DESPAWNED;
	}

	@Override
	public synchronized void abortMove() {
		if (!isStarted())
			return;
		resetMove();
		setAndSendStopMove(owner);
	}

	/**
	 * Initialize values to default ones
	 */
	public synchronized void resetMove() {
		if (owner.getAi().isLogging()) {
			AILogger.moveinfo(owner, "MC perform stop");
		}
		owner.getController().onStopMove();
		setStarted(false);
		targetDestX = 0;
		targetDestY = 0;
		targetDestZ = 0;
		pointX = 0;
		pointY = 0;
		pointZ = 0;
		nextPointFromGeo = false;
	}

	public WalkerRoute getWalkerRoute() {
		return walkerRoute;
	}

	public void setWalkerRoute(WalkerRoute walkerRoute, int stepIndex) {
		this.walkerRoute = walkerRoute;
		this.currentStep = walkerRoute != null ? walkerRoute.getRouteStep(stepIndex) : null;
	}

	public void setRouteStep(RouteStep step) {
		Point2D dest = null;
		if (owner.getWalkerGroup() != null) {
			dest = WalkerGroup.getLinePoint(new Point2D(currentStep.getX(), currentStep.getY()), new Point2D(step.getX(), step.getY()),
				owner.getWalkerGroup().getClusterData(owner));
			this.pointZ = currentStep.getZ();
			owner.getWalkerGroup().setStep(owner, step.getStepIndex());
		} else {
			this.pointZ = step.getZ();
			this.isStop = walkerRoute.getLoopType() == LoopType.NONE && step.isLastStep();
		}
		this.currentStep = step;
		this.pointX = dest == null ? step.getX() : dest.getX();
		this.pointY = dest == null ? step.getY() : dest.getY();
		this.destination = Destination.POINT;
	}

	public RouteStep getCurrentStep() {
		return currentStep;
	}

	private float getReachedPointOffset() {
		if (owner.getAi().getSubState() == AISubState.WALK_PATH && currentStep != null && currentStep.getRestTime() == 0 && !isStop)
			return Math.max(MOVE_OFFSET, owner.getGameStats().getMovementSpeedFloat() * 0.1f);
		return MOVE_OFFSET;
	}

	public boolean isReachedPoint() {
		return PositionUtil.isInRange(owner, pointX, pointY, pointZ, getReachedPointOffset());
	}

	public boolean isNextRouteStepChosen() {
		if (isStop) {
			WalkManager.stopWalking((NpcAI) owner.getAi());
			return false;
		}
		if (walkerRoute == null) {
			WalkManager.stopWalking((NpcAI) owner.getAi());
			if (WalkerFormator.processClusteredNpc(owner, owner.getWorldId(), owner.getInstanceId()))
				return false;

			WalkerRoute route = DataManager.WALKER_DATA.getWalkerRoute(owner.getWorldId(), owner.getSpawn().getWalkerId());
			if (route == null) {
				log.warn("Bad Walker Id: {} - point: {}", owner.getSpawn().getWalkerId(), currentStep != null ? currentStep.getStepIndex() : -1);
				return false;
			}
			setWalkerRoute(route, 0);
		}
		List<RouteStep> routeSteps = walkerRoute.getRouteSteps();
		RouteStep nextStep = currentStep.isLastStep() ? routeSteps.get(0) : routeSteps.get(currentStep.getStepIndex() + 1);
		setRouteStep(nextStep);
		return true;
	}

	public boolean isChangingDirection() {
		return currentStep.getStepIndex() == 0;
	}

	@Override
	public final float getTargetX2() {
		return isStarted() ? targetDestX : owner.getX();
	}

	@Override
	public final float getTargetY2() {
		return isStarted() ? targetDestY : owner.getY();
	}

	@Override
	public final float getTargetZ2() {
		return isStarted() ? targetDestZ : owner.getZ();
	}

	public boolean isStop() {
		return isStop;
	}

	private synchronized void tryStoreStep() {
		if (lastSteps == null)
			lastSteps = new ArrayList<>(3);
		Point3D lastStep = lastSteps.isEmpty() ? null : lastSteps.getLast();
		if (lastStep == null || !PositionUtil.isInRange(owner, lastStep.getX(), lastStep.getY(), lastStep.getZ(), BACK_STEP_DISTANCE)) {
			if (pruneBackSteps()) {
				renderLastSteps();
				return;
			}
			if (owner.getAi().isLogging())
				AILogger.moveinfo(owner, "store back step: X=" + owner.getX() + " Y=" + owner.getY() + " Z=" + owner.getZ());
			lastSteps.add(new Point3D(owner.getX(), owner.getY(), owner.getZ()));
			if (lastSteps.size() > MAX_BACK_STEPS)
				lastSteps.removeFirst();
			renderLastSteps();
		}
	}

	private boolean pruneBackSteps() {
		for (int i = 0; i < lastSteps.size() - 1; i++) {
			Point3D step = lastSteps.get(i);
			if (PositionUtil.isInRange(owner, step.getX(), step.getY(), step.getZ(), BACK_STEP_DISTANCE)
				&& hasDirectPath(step.getX(), step.getY(), step.getZ())) {
				if (owner.getAi().isLogging())
					AILogger.moveinfo(owner, "prune " + (lastSteps.size() - i - 1) + " back step(s) to: X=" + step.getX() + " Y=" + step.getY() + " Z=" + step.getZ());
				lastSteps.subList(i + 1, lastSteps.size()).clear();
				return true;
			}
		}
		return false;
	}

	public synchronized void returnToLastStepOrSpawn() {
		SpawnTemplate spawn = owner.getSpawn();
		if (lastSteps == null || lastSteps.isEmpty() || hasDirectPath(spawn.getX(), spawn.getY(), spawn.getZ())) {
			targetDestX = spawn.getX();
			targetDestY = spawn.getY();
			targetDestZ = spawn.getZ();
			clearBackSteps();
			if (owner.getAi().isLogging())
				AILogger.moveinfo(owner, "recall back step: spawn point");
		} else {
			pruneBackSteps();
			Point3D step = lastSteps.getLast();
			targetDestX = step.getX();
			targetDestY = step.getY();
			targetDestZ = step.getZ();
			renderLastSteps();
			if (owner.getAi().isLogging())
				AILogger.moveinfo(owner, "recall back step: X=" + step.getX() + " Y=" + step.getY() + " Z=" + step.getZ());
			lastSteps.removeLast();
		}
		moveToPoint(targetDestX, targetDestY, targetDestZ);
	}

	private boolean hasDirectPath(float targetX, float targetY, float targetZ) {
		return !GeoService.getInstance().isSegmentBlocked(owner, owner.getX(), owner.getY(), owner.getZ() + 1f, targetX, targetY, targetZ + 1f, 0);
	}

	public synchronized void clearBackSteps() {
		if (lastSteps != null) {
			lastSteps = null;
			renderLastSteps();
		}
	}

	private void renderLastSteps() {
		if (AIConfig.MOVE_DEBUG && owner.getAi().isLogging()) {
			List<Vector3f> vertices = lastSteps == null ? List.of() : lastSteps.stream().map(
				p -> new Vector3f(p.getX(), p.getY(), p.getZ() + 0.2f)).toList();
			PacketSendUtility.broadcastPacket(owner, new SM_RENDER_PATH(vertices), Player::isStaff);
		}
	}
}
