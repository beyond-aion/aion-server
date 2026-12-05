package com.aionemu.gameserver.controllers.movement;

import com.aionemu.gameserver.model.TaskId;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ATTACK_STATUS.LOG;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ATTACK_STATUS.TYPE;
import com.aionemu.gameserver.services.player.PlayerReviveService;
import com.aionemu.gameserver.skillengine.model.Skill;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.stats.StatFunctions;
import com.aionemu.gameserver.world.WorldPosition;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * @author ATracer
 */
public class PlayerMoveController extends PlayableMoveController<Player> {

	/**
	 * Heights in meters: no damage up to the first, death from the second on. A fall in mid air with no ground near enough below is lethal past
	 * the third, or the fourth in fly zones.
	 */
	private static final float MIN_FALL_DAMAGE_HEIGHT = 10, LETHAL_FALL_HEIGHT = 50, MAX_MIDAIR_FALL_HEIGHT = 50, MAX_MIDAIR_FALL_HEIGHT_IN_FLY_ZONE = 100;

	/**
	 * Bounds of the client's stop answering a speed change, see {@link #consumeSpeedChangeStop}.
	 */
	private static final long SPEED_CHANGE_STOP_WINDOW_MILLIS = 700;
	private static final float SPEED_CHANGE_STOP_MIN_SHIFT = 0.01f, SPEED_CHANGE_STOP_MAX_SHIFT = 0.5f;

	private float fallStartZ = Float.NaN;
	private float lastZ = Float.NaN;
	private byte lastMovementMask;
	private long lastPositionFromClientMillis;
	private WorldPosition lastPositionFromClient;
	private long lastRandomMoveLocEffectTimeMillis;
	private volatile long speedInfoSentMillis;
	private final float[] velocity = new float[3];
	/**
	 * True from a click on a point until the client sends a direction or a stop, or the server stops the movement. The position reports of such a move
	 * carry the absolute flag too, so their direction is the one towards the clicked point, at which the offsets of {@link #getPredictedOffset} are cut.
	 */
	private boolean clickMove;
	/**
	 * Squared length (about 7 cm) below which the direction the client sent counts as no direction: the velocity is then zero.
	 * The length is that of the movement vector, or of the clicked point minus the position in a click move. It is not the
	 * distance the player moved, so a player who pushes against an obstacle still sends a full vector and keeps a velocity.
	 */
	private static final float MIN_MOVE_DISTANCE_SQUARED = 0.005f;

	public PlayerMoveController(Player owner) {
		super(owner);
	}

	public byte getLastMovementMask() {
		return lastMovementMask;
	}

	public long getLastPositionFromClientMillis() {
		return lastPositionFromClientMillis;
	}

	public WorldPosition getLastPositionFromClient() {
		return lastPositionFromClient;
	}

	public void resetLastPositionFromClient() {
		lastPositionFromClient = null;
	}

	/**
	 * This method should only be called from player move packets, not any calculated intermediate position updates by the server
	 */
	public void onMoveFromClient() {
		updateLastMove();
		updateVelocity();
		lastMovementMask = getMovementMask();
		lastPositionFromClientMillis = System.currentTimeMillis();
		if (lastPositionFromClient == null || lastPositionFromClient.getMapId() != owner.getWorldId())
			lastPositionFromClient = new WorldPosition(owner.getWorldId(), owner.getX(), owner.getY(), owner.getZ(), owner.getHeading());
		else
			lastPositionFromClient.setXYZH(owner.getX(), owner.getY(), owner.getZ(), owner.getHeading());
		updateMovementModifiers();
	}

	/**
	 * The direction is the one the client sends: the movement vector, or the clicked point for a click move. It is not the displacement since the previous
	 * packet, which still shows the old direction after a turn.
	 */
	private void updateVelocity() {
		byte mask = getMovementMask();
		MoveRequest request = getMoveRequest(mask);
		if (request == MoveRequest.POINT) {
			clickMove = true;
		} else if (request == MoveRequest.DIRECTION || request == MoveRequest.STOP) {
			clickMove = false;
		}
		float dx = 0, dy = 0, dz = 0;
		if ((mask & MovementMask.POSITION) == MovementMask.POSITION) {
			if ((mask & MovementMask.ABSOLUTE) != MovementMask.ABSOLUTE) {
				dx = vectorX;
				dy = vectorY;
				dz = vectorZ;
			} else if (clickMove) { // false for reports which were still on their way when the server stopped the movement, their target is gone
				dx = getTargetX2() - owner.getX();
				dy = getTargetY2() - owner.getY();
				dz = getTargetZ2() - owner.getZ();
			}
		}
		float lengthSquared = dx * dx + dy * dy + dz * dz;
		float length = lengthSquared < MIN_MOVE_DISTANCE_SQUARED ? 0 : (float) Math.sqrt(lengthSquared);
		if (length > 0) {
			float factor = owner.getGameStats().getMovementSpeedFloat() / length;
			velocity[0] = dx * factor;
			velocity[1] = dy * factor;
			velocity[2] = dz * factor;
		} else {
			velocity[0] = velocity[1] = velocity[2] = 0;
		}
	}

	/**
	 * The offset the player covers in the given time at the current velocity, in meters. In a click move the offset is cut at the clicked point, the
	 * target of the last move packet, so the prediction never overshoots it. Under fear or confusion it follows the flee point of the server instead, see
	 * {@link #getControlledOffset}.
	 *
	 * @param seconds the time to predict, in seconds
	 * @return the offset (x, y, z), a new array
	 */
	public float[] getPredictedOffset(float seconds) {
		if (isControlled()) {
			return getControlledOffset(seconds);
		}
		float[] offset = {velocity[0] * seconds, velocity[1] * seconds, velocity[2] * seconds};
		if (!clickMove) {
			return offset;
		}
		return limitOffset(offset, new float[]{owner.getX(), owner.getY(), owner.getZ()}, new float[]{getTargetX2(), getTargetY2(), getTargetZ2()});
	}

	private float[] getControlledOffset(float seconds) {
		float[] from = {owner.getX(), owner.getY(), owner.getZ()};
		float[] to = {targetDestX, targetDestY, targetDestZ};
		float dx = to[0] - from[0], dy = to[1] - from[1], dz = to[2] - from[2];
		float distance = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (!started.get() || !owner.canPerformMove() || distance < 0.01f) {
			return new float[3];
		}
		float factor = getControlledSpeed() * seconds / distance;
		return limitOffset(new float[]{dx * factor, dy * factor, dz * factor}, from, to);
	}

	/**
	 * Shortens an offset to the distance from {@code from} to {@code to}, keeping its direction. An offset that does not reach {@code to} is returned as it is.
	 */
	static float[] limitOffset(float[] offset, float[] from, float[] to) {
		float rx = to[0] - from[0], ry = to[1] - from[1], rz = to[2] - from[2];
		float remaining = (float) Math.sqrt(rx * rx + ry * ry + rz * rz);
		float length = (float) Math.sqrt(offset[0] * offset[0] + offset[1] * offset[1] + offset[2] * offset[2]);
		if (length <= remaining) {
			return offset.clone();
		}
		float factor = remaining / length;
		return new float[]{offset[0] * factor, offset[1] * factor, offset[2] * factor};
	}

	/**
	 * A stop of the server ends the click move as well, so the next prediction does not run towards the old target.
	 */
	@Override
	public void abortMove() {
		super.abortMove();
		clickMove = false;
		velocity[0] = 0;
		velocity[1] = 0;
		velocity[2] = 0;
	}

	private void updateMovementModifiers() {
		switch (getMoveRequest(getMovementMask())) {
			case DIRECTION -> updateMovementModifierDirection();
			case POINT -> setMovementModifierDirection(MovementModifierDirection.FORWARD);
			case STOP -> onMovementStopped();
		}
	}

	/**
	 * Only packets with both POSITION and MANUAL carry a new movement request. All others keep the current direction as long as the movement goes on
	 * (POSITION) or the player is airborne (FALL), so neither turning in mid air nor a plain position update restarts the activation timer.
	 */
	static MoveRequest getMoveRequest(byte movementMask) {
		if ((movementMask & MovementMask.POSITION) == MovementMask.POSITION && (movementMask & MovementMask.MANUAL) == MovementMask.MANUAL)
			return (movementMask & MovementMask.ABSOLUTE) == MovementMask.ABSOLUTE ? MoveRequest.POINT : MoveRequest.DIRECTION;
		if ((movementMask & MovementMask.POSITION) == 0 && (movementMask & MovementMask.FALL) == 0)
			return MoveRequest.STOP;
		return MoveRequest.CONTINUE;
	}

	enum MoveRequest {
		/** Movement along a vector, classified relative to the own heading. */
		DIRECTION,
		/** Movement towards a clicked point, which always counts as forward. */
		POINT,
		CONTINUE,
		STOP
	}

	public void resetToLastPositionFromClient() {
		abortMove();
		if (lastPositionFromClient != null && owner.getWorldId() == lastPositionFromClient.getMapId())
			owner.getPosition().setXYZH(lastPositionFromClient.getX(), lastPositionFromClient.getY(), lastPositionFromClient.getZ(),
					lastPositionFromClient.getHeading());
	}

	/**
	 * Called for move packets in which the player falls. A fall packet that already touches the ground counts as landing.
	 */
	public void updateFalling(float newZ) {
		if (!Float.isNaN(GeoService.getInstance().getZ(owner, newZ + 0.3f, newZ - 0.3f))) {
			stopFalling(newZ);
			return;
		}
		if (isBelowWorld(newZ)) {
			dieFromFall();
			return;
		}
		if (!Float.isNaN(fallStartZ) && newZ < lastZ) {
			float height = fallStartZ - newZ;
			float maxHeight = owner.isInsideFlyZone() ? MAX_MIDAIR_FALL_HEIGHT_IN_FLY_ZONE : MAX_MIDAIR_FALL_HEIGHT;
			if (height > maxHeight && Float.isNaN(GeoService.getInstance().getWalkableZ(owner, newZ, newZ - 2 * maxHeight))) {
				dieFromFall();
				return;
			}
		}
		lastZ = newZ;
		owner.getObserveController().notifyMoveObservers();
	}

	public void onSpeedInfoSent() {
		speedInfoSentMillis = System.currentTimeMillis();
	}

	/**
	 * The client answers a speed change with a stop of its own, though the player stands: the position shifts by about 0.1 m and the
	 * heading may change. Retail counts it as movement, so a snare breaks the cast there. That is not counted here, as the player did not
	 * move; a turn in place keeps the position exactly and is never matched. The stop comes within 0.3 s, the rest of the window is for ping.
	 *
	 * @return True if this stop after a stop is the client's answer to a speed change. Matches once per change.
	 */
	public boolean consumeSpeedChangeStop(byte oldMovementMask, float x, float y, float z) {
		if (getMovementMask() != MovementMask.IMMEDIATE || oldMovementMask != MovementMask.IMMEDIATE)
			return false;
		if (System.currentTimeMillis() - speedInfoSentMillis > SPEED_CHANGE_STOP_WINDOW_MILLIS)
			return false;
		if (!PositionUtil.isInRange(owner, x, y, z, SPEED_CHANGE_STOP_MAX_SHIFT) || PositionUtil.isInRange(owner, x, y, z, SPEED_CHANGE_STOP_MIN_SHIFT))
			return false;
		speedInfoSentMillis = 0;
		return true;
	}

	/**
	 * Called for all other move packets: the player stands on the ground, flies or glides.
	 */
	public void stopFalling(float newZ) {
		stopFalling(newZ, true);
	}

	/**
	 * @param moved False if the packet is not movement, so a running cast does not count it.
	 */
	public void stopFalling(float newZ, boolean moved) {
		if (isBelowWorld(newZ)) {
			dieFromFall();
			return;
		}
		float height = fallStartZ - newZ;
		if (!owner.isFlying() && height > MIN_FALL_DAMAGE_HEIGHT) {
			if (height >= LETHAL_FALL_HEIGHT) {
				dieFromFall();
				return;
			}
			if (!owner.isInSprintMode()) {
				owner.getLifeStats().reduceHp(TYPE.FALL_DAMAGE, StatFunctions.calculateFallDamage(owner, height), 0, LOG.REGULAR, owner);
				owner.getObserveController().notifyAttackedObservers(owner, 0);
			}
		}
		fallStartZ = newZ;
		lastZ = newZ;
		if (moved)
			owner.getObserveController().notifyMoveObservers();
	}

	/**
	 * Lets the next fall start at the given height, as after leaving a windstream or landing from free flight.
	 */
	public void restartFalling(float z) {
		fallStartZ = z;
		lastZ = z;
	}

	/**
	 * Forgets where the current fall started, so a teleport or a landing from a flight path doesn't count as one.
	 */
	public void resetFalling() {
		fallStartZ = Float.NaN;
		lastZ = Float.NaN;
	}

	/**
	 * @return True if the player is more than 2 m below z 0.
	 */
	private static boolean isBelowWorld(float z) {
		return z < -2;
	}

	/**
	 * A lethal fall shows no resurrection options, except in instances that ask for them: the player is revived a second later in the instance, at
	 * an active kisk or at the bind point. A revive already scheduled on death, like the one of PvP zones, is kept.
	 */
	private void dieFromFall() {
		resetFalling();
		if (owner.isDead())
			return;
		if (owner.getController().die(TYPE.FALL_DAMAGE, LOG.REGULAR, owner)
			&& !owner.getWorldMapInstance().getInstanceHandler().showResurrectionOptionsAfterLethalFall()
			&& !owner.getController().hasScheduledTask(TaskId.TELEPORT))
			PlayerReviveService.scheduleReviveAtBase(owner, 1000, 0);
	}

	public void setHasMovedByRandomMoveLocEffect(Skill skill) {
		// delayMillis is required because instant skills (like Power: Emergency Teleport I) are not scheduled with hitTime in endCast
		int delayMillis = skill.isInstantSkill() ? skill.getHitTime() : 0;
		this.lastRandomMoveLocEffectTimeMillis = System.currentTimeMillis() + delayMillis;
	}

	public boolean hasMovedByRandomMoveLocEffect() {
		return lastRandomMoveLocEffectTimeMillis != 0 && System.currentTimeMillis() - lastRandomMoveLocEffectTimeMillis < 300;
	}
}
