package com.aionemu.gameserver.controllers.movement;

import java.util.concurrent.ScheduledFuture;

import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.model.gameobjects.Summon;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.network.aion.serverpackets.SM_MOVE;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.world.World;

/**
 * @author xTz
 */
public class SiegeWeaponMoveController extends SummonMoveController {
	private static final long POSITION_STEP_MS = 667;

	private float pointX;
	private float pointY;
	private float pointZ;
	private volatile MoveStep step;
	private volatile ScheduledFuture<?> positionTask;
	private volatile long movementGeneration;

	public SiegeWeaponMoveController(Summon owner) {
		super(owner);
	}

	/**
	 * @return if destination reached
	 */
	@Override
	public synchronized void moveToDestination() {
		if (!owner.canPerformMove()) {
			if (started.compareAndSet(true, false)) {
				movementGeneration++;
				cancelPositionTask();
				setAndSendStopMove(owner);
				float x = currentX(), y = currentY(), z = currentZ();
				World.getInstance().updatePosition(owner, x, y, z, heading, true);
				step = null;
				updateLastMove();
			}
			return;
		} else if (started.compareAndSet(false, true)) {
			updateLastMove();
			setAndSendStartMove(owner);
		}

		VisibleObject target = owner.getTarget();
		if (target != null) { // update target position, in case target moved
			pointX = target.getX();
			pointY = target.getY();
			pointZ = target.getZ();
		}
		moveToLocation(pointX, pointY, pointZ);
	}

	@Override
	public synchronized void moveToTargetObject() {
		movementGeneration++;
		cancelPositionTask();
		updateLastMove();
		moveToDestination();
	}

	@Override
	public synchronized void abortMove() {
		movementGeneration++;
		cancelPositionTask();
		MoveStep current = step;
		if (current != null && owner.isSpawned()) {
			World.getInstance().updatePosition(owner, currentX(), currentY(), currentZ(), heading, true);
			step = null;
		}
		super.abortMove();
	}

	public float currentX() {
		return coordinateAt(0);
	}

	public float currentY() {
		return coordinateAt(1);
	}

	public float currentZ() {
		return coordinateAt(2);
	}

	private float coordinateAt(int axis) {
		MoveStep current = step;
		if (current == null) {
			return switch (axis) {
				case 0 -> owner.getPosition().getX();
				case 1 -> owner.getPosition().getY();
				default -> owner.getPosition().getZ();
			};
		}
		return current.coordinateAt(System.currentTimeMillis(), axis);
	}

	private void schedulePositionStep(long generation, long delay) {
		positionTask = ThreadPoolManager.getInstance().schedule(() -> runPositionStep(generation), Math.max(1, delay));
	}

	/**
	 * Runs one position step of the walk. The state is changed under the lock; the AI events run outside it, because they call back into this controller.
	 */
	private void runPositionStep(long generation) {
		boolean arrived;
		synchronized (this) {
			if (generation != movementGeneration || !owner.isSpawned())
				return;
			positionTask = null;
			float x = currentX(), y = currentY(), z = currentZ();
			World.getInstance().updatePosition(owner, x, y, z, heading, true);
			updateLastMove();
			step = null;
			arrived = owner.getAi().isDestinationReached();
			if (arrived)
				started.set(false);
		}
		owner.revalidateZones();
		if (arrived) {
			owner.getAi().onGeneralEvent(AIEventType.MOVE_ARRIVED);
			return;
		}
		owner.getAi().onGeneralEvent(AIEventType.MOVE_VALIDATE);
		synchronized (this) {
			if (generation == movementGeneration && owner.isSpawned())
				moveToDestination();
		}
	}

	private void cancelPositionTask() {
		ScheduledFuture<?> task = positionTask;
		if (task != null) task.cancel(false);
		positionTask = null;
	}

	protected void moveToLocation(float targetX, float targetY, float targetZ) {
		boolean destinationChanged = targetX != targetDestX || targetY != targetDestY || targetZ != targetDestZ;
		float ownerX = currentX();
		float ownerY = currentY();
		float ownerZ = currentZ();

		if (targetX != targetDestX || targetY != targetDestY) {
			heading = PositionUtil.getHeadingTowards(ownerX, ownerY, targetX, targetY);
		}

		targetDestX = targetX;
		targetDestY = targetY;
		targetDestZ = targetZ;

		float dist = (float) PositionUtil.getDistance(ownerX, ownerY, ownerZ, targetX, targetY, targetZ);

		if (dist == 0) {
			World.getInstance().updatePosition(owner, ownerX, ownerY, ownerZ, heading, true);
			step = null;
			started.set(false);
			return;
		}
		float speed = Math.max(0.01f, owner.getGameStats().getMovementSpeedFloat());
		int durationMs = Math.max(1, (int) (dist / speed * 1000));
		step = new MoveStep(new float[] { ownerX, ownerY, ownerZ }, new float[] { targetX, targetY, targetZ }, new float[] { targetX, targetY, targetZ }, heading, MovementMask.NPC_MOVE_TO_GOAL, System.currentTimeMillis(), durationMs, speed);
		updateLastMove();
		if (destinationChanged) {
			movementMask = MovementMask.NPC_MOVE_TO_GOAL;
			PacketSendUtility.broadcastPacket(owner, new SM_MOVE(owner));
		}
		started.set(true);
		long generation = movementGeneration;
		cancelPositionTask();
		schedulePositionStep(generation, Math.min(POSITION_STEP_MS, Math.max(1, (long) (dist / speed * 1000))));
	}

}
