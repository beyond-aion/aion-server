package com.aionemu.gameserver.skillengine.effect;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ScheduledFuture;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.configs.main.GeoDataConfig;
import com.aionemu.gameserver.controllers.movement.MovementMask;
import com.aionemu.gameserver.controllers.movement.PlayableMoveController;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.Summon;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.templates.BoundRadius;
import com.aionemu.gameserver.network.aion.serverpackets.SM_MOVE;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * Moves a creature whose movement is taken over by an effect, like fear or confuse, one step at a time. A player is also dropped or slid down by
 * {@link ControlledPlayerFall} between the steps.
 */
abstract class ForcedMovementTask implements Runnable {

	private static final int PLAYER_STEP_INTERVAL = 1000;
	/** An npc takes one step per two thirds of a second, so it arrives just as the next one is issued and never stops in between. */
	private static final int NPC_STEP_INTERVAL = 667;
	/** A fall changes the position on every tick, so the onlookers hear about it far more often than about a target which stays put. */
	private static final int TICKS_PER_FALL_UPDATE = 200 / ControlledPlayerFall.TICK_INTERVAL;
	/** A step which would climb or drop this much or more is discarded. */
	private static final float MAX_STEP_HEIGHT_DIFFERENCE = 4;
	/** How much higher than the previous point of a track the next one may be. */
	private static final float MAX_WALK_CLIMB = 1.5f;
	/** How far apart the ground along the way of a player is sampled for ledges. Closer than a ledge is high, so a ramp never reads as one. */
	private static final float LEDGE_SAMPLE_DISTANCE = 0.25f;
	/** How deep below the top of the walk rays the ground is looked for: a real track descends far less, deeper than that is a hole in the data. */
	private static final float WALK_RAY_DEPTH = 32;
	/** A shorter step than this is not worth taking, the next attempt in another direction may do better. */
	private static final float MIN_SHORT_STEP = 1;
	/** Tangent of the steepest ground a shortened step crosses or ends on, 45°: below the 44-46° at which the client starts to slide him. */
	private static final float MAX_SHORT_STEP_SLOPE = 1;

	protected final Creature effected;
	private Effect effect;
	/** Only a player can be left in the air or on a slope, the server walks everyone else along ground it found itself. */
	private final ControlledPlayerFall fall;
	private final int stepInterval;
	/** A player is ticked often enough for a smooth fall, everyone else only when the next step is due. */
	private final int tickInterval;
	private final int ticksPerStep;
	private int ticksUntilNextStep;
	private int ticksUntilResync;

	protected ForcedMovementTask(Creature effected) {
		this.effected = effected;
		fall = effected instanceof Player player ? new ControlledPlayerFall(player) : null;
		stepInterval = fall != null ? PLAYER_STEP_INTERVAL : NPC_STEP_INTERVAL;
		tickInterval = fall != null ? ControlledPlayerFall.TICK_INTERVAL : NPC_STEP_INTERVAL;
		ticksPerStep = stepInterval / tickInterval;
		ticksUntilNextStep = ticksPerStep;
		ticksUntilResync = ticksPerStep;
	}

	/**
	 * Takes the movement of the effected creature over and schedules the task as the periodic task of the effect. A summon is left where it is: its
	 * position belongs to the client of its master, which neither moves it under these effects nor takes a position from us.
	 */
	static void start(Effect effect, int position, ForcedMovementTask task) {
		Creature effected = task.effected;
		if (task.fall != null)
			task.fall.catchUpWithJump(); // before the stop goes out, so that it already names where he is
		takeOverMovement(effected);
		if (GeoDataConfig.MODE != GeoDataConfig.Mode.ON || effected instanceof Summon)
			return;
		task.effect = effect;
		ScheduledFuture<?> future = ThreadPoolManager.getInstance().scheduleAtFixedRate(task, task.tickInterval, task.tickInterval);
		effect.setPeriodicTask(future, position);
	}

	/**
	 * Stops what the creature was doing before the server took over its movement. The client sends its destination up to a second ahead, so without
	 * this it would keep running there, and the position it reported last must not be used as a starting point for geo lookups anymore, since it stops
	 * reporting for as long as it is not in control.
	 */
	private static void takeOverMovement(Creature effected) {
		effected.getMoveController().abortMove();
		if (effected instanceof Player player)
			player.getMoveController().resetLastPositionFromClient();
	}

	/**
	 * @return True as long as the effect which took over the movement is still on the creature.
	 */
	protected abstract boolean isInControl();

	/**
	 * Called once per step interval, unless the creature is in the air or must not be moved at all.
	 *
	 * @return True if the creature was sent on its way, false if it stays where it is.
	 */
	protected abstract boolean act();

	@Override
	public void run() {
		synchronized (effect) {
			if (effect.hasEnded() || !effected.getMoveController().canStartMove() || !isInControl())
				return;
			runTick();
		}
	}

	private void runTick() {
		// the interval runs on no matter what the target does, so a landing does not trigger a step of its own
		boolean isStepDue = --ticksUntilNextStep <= 0;
		if (isStepDue)
			ticksUntilNextStep = ticksPerStep;
		if (fall != null) { // none of the conditions below hold a fall back
			switch (fall.update()) {
				case FALL_STARTED -> {
					ticksUntilResync = TICKS_PER_FALL_UPDATE;
					return;
				}
				case MOVING -> {
					if (--ticksUntilResync <= 0)
						resync(false);
					return;
				}
				case LANDED -> { // he carries on right away, his client is done landing by the time the packet reaches it
					isStepDue = true;
					ticksUntilNextStep = ticksPerStep;
				}
				case ON_GROUND -> {
					// everyone else's clients see him stand, while his own creeps him down like we do. A position sent to his own client too would make it
					// head there and slide off fast instead, see ControlledPlayerFall#slide
					if (fall.isCreeping() && --ticksUntilResync <= 0)
						resync(false);
				}
			}
		}
		if (!isStepDue)
			return;
		if (effected.getEffectController().isInAnyAbnormalState(AbnormalState.CANT_BE_FORCE_MOVED))
			return; // another effect is holding or throwing it around, and it knows better than us where it is
		if (!act()) {
			if (fall != null)
				holdPosition((Player) effected);
			else if (effected instanceof Npc npc) // no step was taken: an npc that arrived at its last step does not stop by itself
				npc.getMoveController().abortMove();
		}
	}

	/**
	 * Moves the creature one interval worth of running, retrying with a fresh deviation whenever it cannot get anywhere. A flying creature gives up the
	 * step as soon as a direction leaves the flight area, so it stays at the edge of the area rather than flying out of it.
	 *
	 * @param baseHeading the direction to move into, before any deviation
	 * @param deviations maximum deviation from it in heading units (3° each), one entry per attempt
	 */
	protected boolean step(byte baseHeading, byte[] deviations) {
		// exactly one interval worth of running, so the creature arrives just as the next step is issued
		float stepDistance = effected.getGameStats().getMovementSpeedFloat() * stepInterval / 1000f;
		Vector3f shortStep = null;
		byte shortStepHeading = 0;
		float shortStepLength = 0;
		for (byte deviation : deviations) {
			byte heading = (byte) ((baseHeading + Rnd.get(-deviation, deviation) + 120) % 120);
			double radians = Math.toRadians(PositionUtil.convertHeadingToAngle(heading));
			float x = effected.getX() + (float) Math.cos(radians) * stepDistance;
			float y = effected.getY() + (float) Math.sin(radians) * stepDistance;
			if (effected.isFlying() && !effected.getWorldMapInstance().isInsideFlyZone(x, y, effected.getZ()))
				return false;
			Vector3f destination = findStepDestination(x, y);
			if (destination == null) {
				if (effected instanceof Player) {
					Vector3f partial = findShortStepDestination(x, y);
					float length = partial == null ? 0 : (float) PositionUtil.getDistance(effected.getX(), effected.getY(), partial.getX(), partial.getY());
					if (length > shortStepLength) {
						shortStep = partial;
						shortStepHeading = heading;
						shortStepLength = length;
					}
				}
				continue;
			}
			moveTo(destination, heading);
			return true;
		}
		if (shortStep != null) {
			moveTo(shortStep, shortStepHeading);
			return true;
		}
		return false;
	}

	private void moveTo(Vector3f destination, byte heading) {
		if (effected instanceof Npc npc) {
			npc.getMoveController().moveToPoint(destination.getX(), destination.getY(), destination.getZ());
		} else {
			effected.getMoveController().setNewDirection(destination.getX(), destination.getY(), destination.getZ(), heading);
			effected.getMoveController().startMovingToDestination();
		}
		ticksUntilResync = ticksPerStep;
	}

	/**
	 * Where a player goes when no full step in a direction is possible: the farthest point on the way to it that a full step could end at, and on
	 * ground he can stand on all the way. Retail does not do this: its step is always the full second of running or nothing, so a feared player on a
	 * plateau whose ground falls away within that distance stands still for the whole fear, which at a high speed is the case almost anywhere. Here
	 * he runs as far as the ground lets him, and stops at an edge or at the top of a slope he would slide down, never beyond: every point of the way
	 * is ground no steeper than 45°, no point drops more than that slope below the one before, and the end passes the checks of a full step; past a
	 * crest that hides the farther points from him, the last point before it.
	 *
	 * @return The point, at least {@link #MIN_SHORT_STEP} away, or null if there is none.
	 */
	private Vector3f findShortStepDestination(float x, float y) {
		if (effected.isFlying() || GeoDataConfig.MODE != GeoDataConfig.Mode.ON)
			return null;
		GeoService geo = GeoService.getInstance();
		float fromX = effected.getX(), fromY = effected.getY(), fromZ = effected.getZ();
		float distance = (float) PositionUtil.getDistance(fromX, fromY, x, y);
		float width = getBodyWidth();
		if (distance < MIN_SHORT_STEP)
			return null;
		float incX = (x - fromX) * width / distance;
		float incY = (y - fromY) * width / distance;
		Vector3f prev = new Vector3f(fromX, fromY, fromZ);
		List<Vector3f> candidates = new ArrayList<>();
		for (float walked = width; walked <= distance; walked += width) {
			float nextX = prev.getX() + incX, nextY = prev.getY() + incY;
			float groundZ = geo.getZ(effected.getWorldId(), nextX, nextY, prev.getZ() + MAX_WALK_CLIMB, prev.getZ() - width * MAX_SHORT_STEP_SLOPE,
				effected.getInstanceId());
			if (Float.isNaN(groundZ))
				break; // an edge, or ground falling away steeper than he could stand on
			Vector3f next = new Vector3f(nextX, nextY, groundZ);
			if (isBodySegmentBlocked(prev.getX(), prev.getY(), prev.getZ(), next) || !isStandable(next) || !isClimbable(prev, next))
				break;
			prev = next;
			if (walked >= MIN_SHORT_STEP && Math.abs(groundZ - fromZ) < MAX_STEP_HEIGHT_DIFFERENCE)
				candidates.add(next);
		}
		// the straight cast at chest height from where he stands cuts through the crest of ground that rises and falls again, while a nearer point
		// before the crest is still in sight
		for (int i = candidates.size() - 1; i >= 0; i--) {
			if (isCapsuleClear(candidates.get(i)))
				return candidates.get(i);
		}
		return null;
	}

	/**
	 * @return True if the face under the point is no steeper than {@link #MAX_SHORT_STEP_SLOPE}, so he stays standing there.
	 */
	private boolean isStandable(Vector3f point) {
		Vector3f normal = GeoService.getInstance().getSurfaceNormal(effected.getWorldId(), point.getX(), point.getY(), point.getZ() + 0.5f,
			point.getZ() - 0.5f, effected.getInstanceId());
		if (normal == null || normal.getZ() <= 0)
			return false;
		float horizontal = (float) Math.sqrt(normal.getX() * normal.getX() + normal.getY() * normal.getY());
		return horizontal / normal.getZ() <= MAX_SHORT_STEP_SLOPE;
	}

	/**
	 * @return Where a step to the given point goes, or null when it must be discarded and another direction tried. A flight step keeps the height.
	 */
	private Vector3f findStepDestination(float x, float y) {
		if (effected.isFlying()) {
			Vector3f destination = new Vector3f(x, y, effected.getZ());
			return isBodySegmentBlocked(effected.getX(), effected.getY(), effected.getZ(), destination) ? null : destination;
		}
		if (GeoDataConfig.MODE != GeoDataConfig.Mode.ON)
			return new Vector3f(x, y, effected.getZ());
		// the ground under the target is looked for from 3 units above his feet and compared with his feet. Retail compares it with the top of that ray
		// instead, so it never lets a target drop more than 1 unit in a step and could not flee downhill at all
		float groundZ = GeoService.getInstance().getZ(effected.getWorldId(), x, y, effected.getZ() + 3, effected.getZ() - MAX_STEP_HEIGHT_DIFFERENCE,
			effected.getInstanceId());
		if (Float.isNaN(groundZ) || Math.abs(groundZ - effected.getZ()) >= MAX_STEP_HEIGHT_DIFFERENCE)
			return null;
		Vector3f destination = new Vector3f(x, y, groundZ);
		return isTrackClear(destination) && isCapsuleClear(destination) ? destination : null;
	}

	/**
	 * Walks the track to the target in steps of the creature's width: ground under every step point, a climb of no more than 1.5 units per step, and
	 * every part of the way clear at body height. A step blocked anywhere along the way is discarded, so the target stops short of an obstacle instead
	 * of running into it.
	 */
	private boolean isTrackClear(Vector3f target) {
		GeoService geo = GeoService.getInstance();
		float fromX = effected.getX(), fromY = effected.getY(), fromZ = effected.getZ();
		float distance = (float) PositionUtil.getDistance(fromX, fromY, fromZ, target.getX(), target.getY(), target.getZ());
		if (distance <= 0.001f)
			return true;
		float width = getBodyWidth();
		float incX = (target.getX() - fromX) * width / distance;
		float incY = (target.getY() - fromY) * width / distance;
		float rayTop = Math.max(fromZ, target.getZ()) + 1;
		Vector3f prev = new Vector3f(fromX, fromY, fromZ);
		for (float walked = width; walked < distance; walked += width) {
			float nextX = prev.getX() + incX, nextY = prev.getY() + incY;
			float groundZ = geo.getZ(effected.getWorldId(), nextX, nextY, rayTop, rayTop - WALK_RAY_DEPTH, effected.getInstanceId());
			if (Float.isNaN(groundZ) || groundZ > prev.getZ() + MAX_WALK_CLIMB)
				return false;
			Vector3f next = new Vector3f(nextX, nextY, groundZ);
			if (isBodySegmentBlocked(prev.getX(), prev.getY(), prev.getZ(), next) || !isClimbable(prev, next))
				return false;
			prev = next;
		}
		return target.getZ() <= prev.getZ() + MAX_WALK_CLIMB && !isBodySegmentBlocked(prev.getX(), prev.getY(), prev.getZ(), target)
			&& isClimbable(prev, target);
	}

	/**
	 * Looks for a ledge on the straight way between two points of a player's track that is higher than his client walks up without a jump: a kerb, a
	 * low wall or the edge of a platform. His client stops him at its foot, and so does everyone else's for their copy of him, so a step over it would
	 * only put him on top of it with the next one, a jump of meters.
	 * <p>
	 * Stricter than retail: retail takes the ground of a step anywhere from 1 m below to 7 m above him and walks him over such ledges, with the same
	 * jump on every client. Returning true here for everyone gives that back.
	 *
	 * @return True if there is no such ledge, always for anyone but a player.
	 */
	private boolean isClimbable(Vector3f from, Vector3f to) {
		if (!(effected instanceof Player))
			return true;
		GeoService geo = GeoService.getInstance();
		int samples = (int) Math.ceil(PositionUtil.getDistance(from.getX(), from.getY(), to.getX(), to.getY()) / LEDGE_SAMPLE_DISTANCE);
		float lastZ = from.getZ();
		for (int i = 1; i <= samples; i++) {
			float z = to.getZ();
			if (i < samples) {
				float x = from.getX() + (to.getX() - from.getX()) * i / samples;
				float y = from.getY() + (to.getY() - from.getY()) * i / samples;
				z = geo.getZ(effected.getWorldId(), x, y, lastZ + MAX_WALK_CLIMB, lastZ - WALK_RAY_DEPTH, effected.getInstanceId());
				if (Float.isNaN(z))
					continue;
			}
			if (z > lastZ + PlayableMoveController.STEP_HEIGHT)
				return false;
			lastZ = z;
		}
		return true;
	}

	/**
	 * Casts one more straight segment at half his height, from where he stands to the target: obstacles only as tall as his chest, which the casts at
	 * body height pass over, still block the step.
	 */
	private boolean isCapsuleClear(Vector3f target) {
		float halfHeight = getBodyHeight() / 2;
		return !GeoService.getInstance().isSegmentBlocked(effected, effected.getX(), effected.getY(), effected.getZ() + halfHeight, target.getX(),
			target.getY(), target.getZ() + halfHeight, 0);
	}

	/**
	 * @return True if a cast at body height from the given point to the target is blocked: both ends are raised by his height, but at least 1.5 units,
	 *         and the cast runs on past the target by his width, so a wall right behind the target blocks too.
	 */
	private boolean isBodySegmentBlocked(float x, float y, float z, Vector3f target) {
		float raise = Math.max(getBodyHeight(), 1.5f);
		return GeoService.getInstance().isSegmentBlocked(effected, x, y, z + raise, target.getX(), target.getY(), target.getZ() + raise, getBodyWidth());
	}

	private float getBodyWidth() {
		float width = 2 * effected.getObjectTemplate().getBoundRadius().getMaxOfFrontAndSide();
		return width > 0 ? width : 2 * BoundRadius.DEFAULT.getMaxOfFrontAndSide(); // the track would never get anywhere in steps of zero
	}

	private float getBodyHeight() {
		float height = effected.getObjectTemplate().getBoundRadius().getUpper();
		return height > 0 ? height : BoundRadius.DEFAULT.getUpper();
	}

	/**
	 * Sends the position to everyone around, so clients which extrapolated a slide or a fall of their own snap back onto what the server believes.
	 * Retail sends nothing at all in these moments, which is what makes a target that got stuck impossible to hit for everyone else.
	 *
	 * @param toSelf whether his own client gets it too, which only makes sense where it moves him the same way as the server does
	 */
	private void resync(boolean toSelf) {
		if (fall.isFalling()) {
			ticksUntilResync = TICKS_PER_FALL_UPDATE;
			fall.sendFallArc();
			return;
		}
		ticksUntilResync = ticksPerStep;
		PacketSendUtility.broadcastToSightedPlayers(effected, new SM_MOVE(effected, MovementMask.IMMEDIATE), toSelf);
	}

	/**
	 * Ends the step he arrived at and tells everyone, himself included, where the server has him. While no step can be found, his own client gets no
	 * position from anywhere else, so it would show him somewhere else than everyone else sees him after a slip. It walks him back to that position,
	 * except on ground steeper than 44°: wanting to move there makes it slide him off fast, see ControlledPlayerFall#slide, so there it keeps creeping
	 * him down the way the server does.
	 */
	private void holdPosition(Player player) {
		ticksUntilResync = ticksPerStep;
		player.getMoveController().abortMove(); // tells everyone else
		if (!fall.isOnSlipperyGround())
			PacketSendUtility.sendPacket(player, new SM_MOVE(player));
	}
}
