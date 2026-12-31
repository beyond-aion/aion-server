package com.aionemu.gameserver.controllers.movement;

import com.aionemu.gameserver.configs.main.GeoDataConfig;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.network.aion.serverpackets.SM_MOVE;
import com.aionemu.gameserver.taskmanager.tasks.PlayerMoveTaskManager;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.stats.StatFunctions;
import com.aionemu.gameserver.world.World;
import com.aionemu.gameserver.world.WorldPosition;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * @author ATracer base class for summon & player move controller
 */
public abstract class PlayableMoveController<T extends Creature> extends CreatureMoveController<T> {

	/** The steepest ground (its tangent) a client stands and walks on, 46°. Anything steeper it lets the character slide down. */
	public static final float MAX_STANDING_SLOPE = (float) Math.tan(Math.toRadians(46));
	/**
	 * The steepest ground (its tangent), 60°, that a step he takes under control follows down. His client heading for the end of the step keeps to such
	 * a face rather than sliding off it: every touch takes away only the speed pressing into it. Ground falling away steeper than that within one
	 * update is an edge.
	 */
	private static final float MAX_FOLLOWED_SLOPE = (float) Math.tan(Math.toRadians(60));
	/** Closer to his destination than this, the server has walked him there. */
	private static final float ARRIVAL_DISTANCE = 0.01f;
	/** How high a ledge the client walks up without jumping. */
	public static final float STEP_HEIGHT = 0.5f;

	private boolean sendMovePacket = true;
	private final MovementModifierState movementModifierState = new MovementModifierState();

	public float vehicleX;
	public float vehicleY;
	public float vehicleZ;

	public float vectorX;
	public float vectorY;
	public float vectorZ;
	public byte glideFlag;
	// TODO remember where the player stepped on, block item use and crafting while aboard, and save that point on logout
	/** The moving object the creature stands on, zero when there is none. The id is the one the clients know it by, the server never resolves it. */
	public int vehicleId;
	/** The part of that object which vehicleX, vehicleY and vehicleZ are relative to. */
	public int vehiclePartId;
	// TODO reject the move when the client claims this wind box but the player is outside it (needs the wind box shapes)
	/** The wind box the creature is lifted by while gliding, set with the wind box flag. Its id is the location id of a WIND_BOX fly path in windstreams.xml. */
	public int windBoxId;

	public PlayableMoveController(T owner) {
		super(owner);
	}

	@Override
	public void startMovingToDestination() {
		updateLastMove();
		if (owner.canPerformMove() && isControlled()) {
			setStarted(true);
			if (!isStarted())
				return;
			// anything which stops his movement, like a knockback, unregisters him, and without registering him again every step he would never move
			PlayerMoveTaskManager.getInstance().addPlayer(owner);
			if (sendMovePacket) { // send a new direction right away, instead of letting the next scheduled position update send it
				this.movementMask = MovementMask.NPC_STARTMOVE;
				sendForcedMovePacket();
			}
		}
	}

	private boolean isControlled() {
		return owner.getEffectController().isUnderFear() || owner.getEffectController().isConfused();
	}

	private void sendForcedMovePacket() {
		PacketSendUtility.broadcastPacketAndReceive(owner, new SM_MOVE(owner));
		sendMovePacket = false;
	}

	@Override
	public void moveToDestination() {
		if (!owner.canPerformMove()) {
			if (setStarted(false)) {
				setAndSendStopMove(owner);
				updateLastMove();
				onMovementStopped();
			}
			return;
		}

		if (sendMovePacket && isControlled()) {
			sendForcedMovePacket();
		}

		// must be read before the destination: move packets and effects set his position last, so a step from an outdated position is noticed below
		WorldPosition position = owner.getPosition();
		int positionVersion = position.getVersion();

		// abortMove() clears the destination to 0, 0, 0 before it unregisters him, and a tick of the move task already running in another thread would
		// otherwise walk him towards the corner of the map, straight through the ground: at the end of a fear this put players hundreds of meters away
		float destX = targetDestX;
		float destY = targetDestY;
		float destZ = targetDestZ;
		if (destX == 0 && destY == 0 && destZ == 0)
			return;

		float x = position.getX();
		float y = position.getY();
		float z = position.getZ();

		float dist = (float) PositionUtil.getDistance(x, y, z, destX, destY, destZ);
		if (dist < ARRIVAL_DISTANCE)
			return;

		// server side controlled movement (fear, confuse) is not affected by the activation and deactivation delays of movement modifiers, since those
		// only apply to movement requested by the client. The speed penalty for moving sideways or backwards applies immediately.
		float currentSpeed = StatFunctions.adjustSpeedByMovementModifier(calculateMovementDirection(), owner.getGameStats().getMovementSpeedFloat());
		long nowMillis = System.currentTimeMillis();
		long msElapsed = Math.max(0, nowMillis - lastMoveUpdate); // a packet may have updated it after nowMillis was taken
		float futureXYDistPassed = Math.min(currentSpeed * msElapsed / 1000f, dist);
		float futureZDistPassed = isJumping() ? Math.min(2 * msElapsed / 1000f, dist) : futureXYDistPassed;

		float distXYFraction = futureXYDistPassed / dist;
		float distZFraction = isJumping() ? futureZDistPassed / dist : distXYFraction;
		float newX = (destX - x) * distXYFraction + x;
		float newY = (destY - y) * distXYFraction + y;
		float newZ = (destZ - z) * distZFraction + z;
		if (isControlled() && !owner.isFlying())
			newZ = followGround(newX, newY, z, futureXYDistPassed);

		/*
		 * if ((movementMask & MovementMask.MOUSE) == 0) { targetDestX = newX + vectorX; targetDestY = newY + vectorY; targetDestZ = newZ + vectorZ; }
		 */

		if (!World.getInstance().updatePositionIfUnchanged(owner, position, positionVersion, newX, newY, newZ, heading, false))
			return;
		if (isControlled()) // the client does not report where the server takes him, so nothing else would notice that he entered water or left a zone
			owner.getController().updateZone();
		lastMoveUpdate = nowMillis;
	}

	/**
	 * The client walks a character it lost control over along the ground towards its destination, not along the straight line to it, so neither
	 * does the server. It climbs no steeper than it lets him stand, but on the way down it keeps him on faces up to {@link #MAX_FOLLOWED_SLOPE}.
	 * Ground deeper than that is an edge he walks off, and he keeps his height there for the fall to take over.
	 *
	 * @return The height of the ground he walks onto, or his current height if he walked off an edge.
	 */
	private float followGround(float x, float y, float z, float xyDistance) {
		if (GeoDataConfig.MODE != GeoDataConfig.Mode.ON)
			return z;
		float groundZ = GeoService.getInstance().getZ(owner.getWorldId(), x, y, z + xyDistance * MAX_STANDING_SLOPE + STEP_HEIGHT,
			z - xyDistance * MAX_FOLLOWED_SLOPE, owner.getInstanceId());
		return Float.isNaN(groundZ) ? z : groundZ;
	}

	/**
	 * @return True while the server walks him to a destination, until something stops him, even after he arrived.
	 */
	public boolean isMovingToDestination() {
		return isStarted();
	}

	/**
	 * @return True while the server walks him to a destination he has not reached yet.
	 */
	public boolean isWalkingToDestination() {
		return isStarted()
			&& PositionUtil.getDistance(owner.getX(), owner.getY(), owner.getZ(), targetDestX, targetDestY, targetDestZ) >= ARRIVAL_DISTANCE;
	}

	@Override
	public void abortMove() {
		setStarted(false);
		onMovementStopped();
		PlayerMoveTaskManager.getInstance().removePlayer(owner);
		targetDestX = 0;
		targetDestY = 0;
		targetDestZ = 0;
		setAndSendStopMove(owner);
	}

	@Override
	public void setNewDirection(float x, float y, float z) {
		if (targetDestX != x || targetDestY != y || targetDestZ != z) {
			sendMovePacket = true;
		}
		super.setNewDirection(x, y, z);
	}

	/**
	 * Feeds the currently requested movement direction into the movement modifier state. Must only be called for movements requested by the client, since
	 * movement modifiers don't apply to server side controlled movement (there are no direction arrows while under fear, for example).
	 * <p>
	 * The requested destination is used instead of the covered distance, because the client sends position updates only about every 672 ms. Movement
	 * during that period is not necessarily a straight line, so the covered distance would be misclassified whenever the heading changes (turning with
	 * the mouse while running forward would look like sideways movement).
	 */
	public void updateMovementModifierDirection() {
		setMovementModifierDirection(calculateMovementDirection());
	}

	protected void setMovementModifierDirection(MovementModifierDirection direction) {
		movementModifierState.setMoveState(direction.getMoveStateFlag());
	}

	/**
	 * @return The direction of the movement towards the current destination, or {@link MovementModifierDirection#NONE} if there is no destination to move
	 *         to (stop packet, turning on the spot or jumping on the spot). Must be called after the position update, since the direction is calculated
	 *         from the current position towards the destination.
	 */
	private MovementModifierDirection calculateMovementDirection() {
		if (PositionUtil.isInRange(owner.getX(), owner.getY(), targetDestX, targetDestY, MOVE_CHECK_OFFSET))
			return MovementModifierDirection.NONE;
		return calculateDirection(PositionUtil.getHeadingTowards(owner.getX(), owner.getY(), targetDestX, targetDestY), heading);
	}

	/**
	 * Compares two client headings (120 units of 3° each), folds the difference into 0..60 and treats <= 15 units as forward and >= 45 units as
	 * backward, i.e. a 90° wide forward cone.
	 * <p>
	 * The arithmetic must stay integer. Comparing degrees instead is asymmetric, because only the own heading is quantized to 3° steps while the angle
	 * towards the destination is not: a diagonal then lands at 45° ± 1.5° and falls on either side of the boundary depending on which diagonal it is.
	 * Quantizing both sides puts every diagonal at exactly 15 units.
	 */
	static MovementModifierDirection calculateDirection(byte destinationHeading, byte ownHeading) {
		int headingDiff = (destinationHeading + 120 - ownHeading) % 120;
		if (headingDiff > 60)
			headingDiff = 120 - headingDiff;
		if (headingDiff <= 15)
			return MovementModifierDirection.FORWARD;
		return headingDiff >= 45 ? MovementModifierDirection.BACKWARD : MovementModifierDirection.SIDEWAYS;
	}

	public void onMovementStopped() {
		movementModifierState.setMoveState(MovementModifierState.MoveState.NONE);
	}

	/**
	 * @return The currently active movement directions as a {@link MovementModifierState.MoveState} bit mask.
	 */
	public int getMoveState() {
		return movementModifierState.getMoveState();
	}
}
