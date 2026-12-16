package com.aionemu.gameserver.controllers.movement;

import com.aionemu.gameserver.ai.NpcTimer;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.world.MapRegion;
import com.aionemu.gameserver.world.World;
import com.aionemu.gameserver.world.WorldPosition;

final class NpcStepTracker {

	private final Npc owner;
	private final NpcMoveTimers timers;
	private final NpcMovementPackets packets;
	private final Runnable onRegionBoundary;

	/**
	 * The step the NPC walks now, or null when none runs. Written in the work queue only. Read without a lock by
	 * {@link #currentX}, {@link #currentY} and {@link #currentZ}, which compute the NPC's position from it.
	 */
	private volatile MoveStep step;
	/** Set while the walk runs the stage that follows a step which was due (the NPC does not stand still), see {@link #startsFromStanding}. */
	private boolean stageContinuesStep;
	/**
	 * Number of the newest step or interruption. Code that calls out of the movement in between (the arrival check around the AI, the navigation
	 * search, the region boundary commit) compares it to see whether its step is still the running one.
	 */
	private int stepNo;
	private volatile PositionSnapshot committedPosition;
	/**
	 * The position the move observers were told about last, see {@link #pollMoved}
	 */
	private float notifiedX, notifiedY, notifiedZ;

	NpcStepTracker(Npc owner, NpcMoveTimers timers, NpcMovementPackets packets, Runnable onRegionBoundary) {
		this.owner = owner;
		this.timers = timers;
		this.packets = packets;
		this.onRegionBoundary = onRegionBoundary;
	}

	MoveStep current() {
		return step;
	}

	boolean hasStep() {
		return step != null;
	}

	int number() {
		return stepNo;
	}

	/**
	 * Whether the step with this number is still the running one.
	 */
	boolean isRunning(int stepNumber) {
		return stepNo == stepNumber && step != null;
	}

	void start(MoveStep next) {
		step = next;
		stepNo++;
	}

	void clearKeepingNumber() {
		step = null;
	}

	/**
	 * Replaces the running step by the same step at a new speed, see {@link MoveStep#atSpeedFrom}. The step number stays: no step starts, so
	 * callers that check the number still see the same step. The step is not null.
	 */
	void replaceKeepingNumber(MoveStep changed) {
		step = changed;
	}

	void setStageContinuesStep(boolean value) {
		stageContinuesStep = value;
	}

	/**
	 * Whether something else moved the NPC while the step runs (a knockback, pull, dash or teleport): the stored position no longer matches
	 * the last world position committed by this controller. The step is not null.
	 */
	boolean movedExternally() {
		WorldPosition stored = owner.getPosition();
		return hasExternalPositionChange(stored);
	}

	private boolean hasExternalPositionChange(WorldPosition stored) {
		PositionSnapshot committed = committedPosition;
		return committed == null || stored.getX() != committed.x() || stored.getY() != committed.y() || stored.getZ() != committed.z();
	}

	void markPositionCommitted() {
		WorldPosition stored = owner.getPosition();
		committedPosition = new PositionSnapshot(stored.getX(), stored.getY(), stored.getZ());
	}

	/** Schedules the region boundary timer at the time the running step enters another map region, found by bisection; none if the step stays in its region. */
	void scheduleNextRegionBoundary(MoveStep running) {
		cancelRegionBoundaryTask();
		if (!owner.isSpawned() || running == null)
			return;
		WorldPosition stored = owner.getPosition();
		if (stored.getMapRegion() == null)
			return;
		var mapInstance = stored.getWorldMapInstance();
		long now = System.currentTimeMillis();
		long due = running.dueMs();
		if (due <= now)
			return;
		MapRegion currentRegion = stored.getMapRegion();
		float[] atNow = running.positionAt(now);
		if (mapInstance.getRegion(atNow[0], atNow[1], atNow[2]) != currentRegion) {
			scheduleRegionBoundary(now + 1);
			return;
		}
		float[] atDue = running.positionAt(due);
		if (mapInstance.getRegion(atDue[0], atDue[1], atDue[2]) == currentRegion)
			return;
		long low = now + 1;
		long high = due;
		while (low < high) {
			long middle = low + (high - low) / 2;
			float[] position = running.positionAt(middle);
			if (mapInstance.getRegion(position[0], position[1], position[2]) == currentRegion)
				low = middle + 1;
			else
				high = middle;
		}
		if (low < due)
			scheduleRegionBoundary(low);
	}

	/** Schedules the region boundary timer at the given time in epoch milliseconds, at least 1 ms from now. */
	private void scheduleRegionBoundary(long dueTime) {
		timers.schedule(NpcTimer.REGION_BOUNDARY, Math.max(1, dueTime - System.currentTimeMillis()), onRegionBoundary);
	}

	private void cancelRegionBoundaryTask() {
		timers.cancel(NpcTimer.REGION_BOUNDARY);
	}

	/**
	 * Writes the position that the running step gives for this moment as the stored position, without a packet. Used when the step ends or
	 * is interrupted. The step is not null.
	 */
	void settleOnStep() {
		if (!owner.isSpawned()) {
			return;
		}
		MoveStep running = step;
		float[] position = running.positionAt(System.currentTimeMillis());
		World.getInstance().updatePositionByOwnMovement(owner, position[0], position[1], position[2], running.heading(), false);
		markPositionCommitted();
	}

	/**
	 * The x coordinate of the NPC at this moment. Movement is interpolated from its active step; the stored position is only the last
	 * committed world/region position. If another controller moved the NPC, its new stored position takes precedence.
	 */
	float currentX() {
		MoveStep running = step;
		WorldPosition stored = owner.getPosition();
		if (running == null || hasExternalPositionChange(stored)) {
			return stored.getX();
		}
		return running.coordinateAt(System.currentTimeMillis(), 0);
	}

	/**
	 * The y coordinate of the NPC at this moment, see {@link #currentX}.
	 */
	float currentY() {
		MoveStep running = step;
		WorldPosition stored = owner.getPosition();
		if (running == null || hasExternalPositionChange(stored)) {
			return stored.getY();
		}
		return running.coordinateAt(System.currentTimeMillis(), 1);
	}

	/**
	 * The z coordinate of the NPC at this moment, see {@link #currentX}.
	 */
	float currentZ() {
		MoveStep running = step;
		WorldPosition stored = owner.getPosition();
		if (running == null || hasExternalPositionChange(stored)) {
			return stored.getZ();
		}
		return running.coordinateAt(System.currentTimeMillis(), 2);
	}

	/**
	 * Samples all three coordinates at the same time for navigation and movement notifications. Returns x, y and z of the same instant. The caller must not
	 * modify the returned array.
	 */
	float[] currentPosition() {
		MoveStep running = step;
		WorldPosition stored = owner.getPosition();
		if (running == null || hasExternalPositionChange(stored))
			return new float[]{stored.getX(), stored.getY(), stored.getZ()};
		return running.positionAt(System.currentTimeMillis());
	}

	/** The full curve of the active walking stage, or null when the NPC is on a straight stage or standing. */
	float[][] currentWalkCurve() {
		MoveStep running = step;
		if (running == null || running.arc() == null || running.dueMs() <= System.currentTimeMillis()
				|| hasExternalPositionChange(owner.getPosition())) {
			return null;
		}
		return running.arc().debugVertices();
	}

	/** Used immediately after starting a navigation stage. */
	boolean isStepCurved() {
		return step != null && step.arc() != null;
	}

	/**
	 * Whether the NPC stands still when the stage starts: no step is running and the stage does not follow a step that was due (a corner of the
	 * path). Only a stage that starts from standing may turn on an arc.
	 */
	boolean startsFromStanding() {
		return step == null && !stageContinuesStep;
	}

	/**
	 * Forgets the running step without placing the NPC and drops its due task.
	 */
	void dropStep() {
		packets.logStepCut(step);
		stepNo++;
		timers.cancel(NpcTimer.STEP_END);
		cancelRegionBoundaryTask();
		step = null;
	}

	/**
	 * Ends the running step at once. The stored position becomes the position that the step gives for this moment, and the due task is
	 * dropped. Used when the walk is aborted or reset, and when the NPC cannot move. The caller sends the stop packet.
	 */
	void interruptStep() {
		if (step != null && !movedExternally()) {
			settleOnStep();
		}
		dropStep();
	}

	/**
	 * @return true if the interpolated NPC position changed since the last call, so observers are notified only when movement occurred.
	 */
	boolean pollMoved() {
		float[] position = currentPosition();
		boolean moved = position[0] != notifiedX || position[1] != notifiedY || position[2] != notifiedZ;
		notifiedX = position[0];
		notifiedY = position[1];
		notifiedZ = position[2];
		return moved;
	}

	/**
	 * Resets the movement observer baseline after the normal start-move notifications.
	 */
	void resetMovementObserverPosition() {
		WorldPosition position = owner.getPosition();
		notifiedX = position.getX();
		notifiedY = position.getY();
		notifiedZ = position.getZ();
	}
}
