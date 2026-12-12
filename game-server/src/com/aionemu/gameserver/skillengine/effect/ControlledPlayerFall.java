package com.aionemu.gameserver.skillengine.effect;

import com.aionemu.gameserver.configs.main.GeoDataConfig;
import com.aionemu.gameserver.controllers.movement.MovementMask;
import com.aionemu.gameserver.controllers.movement.PlayableMoveController;
import com.aionemu.gameserver.controllers.movement.PlayerMoveController;
import com.aionemu.gameserver.geoEngine.collision.CollisionIntention;
import com.aionemu.gameserver.geoEngine.collision.IgnoreProperties;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.serverpackets.SM_MOVE;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.world.World;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * Drops a player whose movement an effect took over when he ends up in the air, and slides him down ground too steep to stand on, the way his
 * client does. Retail does neither and leaves the server side position where it was while every client moves the character on its own, so nobody
 * can interact with him afterwards. Without this class, that is what we would get back.
 */
final class ControlledPlayerFall {

	enum State {
		/** He stands on the ground and may be stepped. */
		ON_GROUND,
		/** He just reached the ground and may be stepped right away. */
		LANDED,
		/** He just left the ground. */
		FALL_STARTED,
		/** He is in the air or sliding, no step must be taken. */
		MOVING
	}

	static final int TICK_INTERVAL = 50;
	private static final float TICK_SECONDS = TICK_INTERVAL / 1000f;
	/** The slope and an edge take several lookups to check, so they are checked less often than the ground below him is looked for. */
	private static final int TICKS_PER_SLOPE_CHECK = 200 / TICK_INTERVAL;
	/** A player higher above the ground than this is airborne, a hundredth of the height of the collider the client puts around him. */
	private static final float MAX_GROUND_DISTANCE = 0.006f;
	/** Ground up to this far above his feet still is the ground he stands on, the last position his client reported may lie slightly below ours. */
	private static final float MAX_GROUND_ABOVE = 0.5f;
	/** Downward acceleration in units per second², the one a client applies to a character who fell on foot. */
	private static final float GRAVITY = 9.81f;
	/** The client drops a character who just left the air with this instead. */
	private static final float DIVE_GRAVITY = 22;
	/**
	 * Horizontal speed of a slide down ground steeper than 46°, per unit of the horizontal part of its normal (sin of the inclination). The client
	 * does not accelerate a character there: every contact with that ground takes away the speed pressing into it, damps the rest towards the speed
	 * he wants (none, while an effect moves him) and adds the horizontal part of the normal, as long as he moves slower than 5 units per second. He
	 * steps down at sin plus what gravity adds during a frame, measured 1.03-1.07 * sin (0.75 on 46°, 0.8 on 51°, 0.95 on 70°), whatever speed he
	 * hit the slope with.
	 */
	private static final float SLIDE_PUSH = 1.04f;
	/** Ground steeper than this (its tangent), 44°, no longer holds him still: the client lets him creep down it until it gets steeper than 46°. */
	private static final float MIN_CREEP_SLOPE = (float) Math.tan(Math.toRadians(44));
	/**
	 * How strongly the client pulls a character on the ground towards the speed it wants, per second. Against gravity along the slope this leaves one
	 * who wants to stand creeping down at g * sin / 46, about a tenth of a unit per second.
	 */
	private static final float GROUND_INERTIA = 46;
	/**
	 * How far from his feet the ground is sampled to tell how steep it is and which way it falls. The client takes the face he stands on, so the
	 * samples stay close enough to land on it too.
	 */
	private static final float SLOPE_PROBE_DISTANCE = 0.1f;
	/** A sample farther above or below him than this hit a ledge or a wall next to him rather than the ground under his feet. */
	private static final float SLOPE_PROBE_HEIGHT = 0.5f;
	/**
	 * Where neither sample along an axis finds ground that close, he stands on a face steeper than 78° along it, and the samples look this far
	 * instead. Otherwise the top of a wall reads as level ground there, he is stood on it, and his client, which sees the wall, drops him off it.
	 */
	private static final float STEEP_PROBE_HEIGHT = 2;
	/**
	 * Ground which lies this much deeper next to him than the slope he creeps down leads there is an edge rather than more of the slope, and he is
	 * not put down there.
	 */
	private static final float MAX_SLIDE_DROP = 0.5f;
	/** A drop with no ground at all this far below it is a crack in the geo data rather than a cliff, as long as the server is the one moving him. */
	private static final float MIN_SUPPORTED_DROP = 30;
	/** Radius of the cylinder the client puts around him. */
	private static final float COLLIDER_RADIUS = 0.4f;
	/**
	 * How far above his feet the bottom of that cylinder is, which is also the highest ledge he walks up. Over an edge the cylinder sits down on it
	 * with his feet this far below, and holds him there until his middle is farther out than the radius.
	 */
	private static final float COLLIDER_BOTTOM = 0.5f;
	/** How far apart in height the edge and the bottom of the cylinder may be when checking whether he still hangs on it. */
	private static final float LEDGE_TOLERANCE = 0.05f;
	/** How long after his last own move packet his position counts as one the server walked him to. */
	private static final long CLIENT_POSITION_MILLIS = 1000;

	private final Player player;
	private int ticksUntilSlopeCheck = 1;
	private boolean groundSettled;
	private boolean falling;
	private boolean sliding;
	private boolean creeping;
	/**
	 * He takes a step across ground too steep to stand on. His client heads for its end and keeps to the face on the way, in the air the whole time,
	 * so the way down counts as a fall that ends on ground he can stand on.
	 */
	private boolean steepStep;
	/** He hangs on an edge by the bottom of the cylinder, with nothing under his feet. */
	private boolean hanging;
	/** The fall started from a standstill, so he can come to rest on the edge he left, and where it started. */
	private boolean mayHang;
	private float fallTopZ;
	/** Height where he last touched the ground before a jump he is still in, or {@link Float#NaN}. Above it his client drops him faster. */
	private float takeoffZ = Float.NaN;
	/** Tangent of the ground under him and the horizontal unit vector pointing down it, as of the last check. */
	private float slope, downhillX, downhillY;
	private float slideSpeed;
	private float gravity;
	private float fallSpeed;
	/** Horizontal speed of the hop he is in down ground too steep to stand on, see {@link #slide(float)}. */
	private float hopVX, hopVY;
	/** The hop could not go where it headed, a wall or a crack in our data was in the way. */
	private boolean hopBlocked;
	/** Where the last blocked hop left him. He stays there until something else moves him, the next hop would only hit the same wall. */
	private float wedgedX = Float.NaN, wedgedY = Float.NaN;

	ControlledPlayerFall(Player player) {
		this.player = player;
	}

	/**
	 * Puts him where the jump he is in has carried him by now. The client reports the start of a jump only, and drops the character from wherever the
	 * jump has taken it when it loses control, so without this the fall would start back at the takeoff.
	 */
	void catchUpWithJump() {
		Vector3f jump = player.getMoveController().getJumpPosition();
		takeoffZ = player.getMoveController().getJumpStartZ();
		player.getMoveController().onJumpEnded();
		if (jump == null || GeoDataConfig.MODE != GeoDataConfig.Mode.ON || player.isFlying())
			return;
		GeoService geo = GeoService.getInstance();
		Vector3f reached = geo.getClosestCollision(player, jump.getX(), jump.getY(), jump.getZ(), false, CollisionIntention.DEFAULT_COLLISIONS.getId(),
			IgnoreProperties.ANY_RACE);
		// the arc may already have come down to the ground, or below it
		float groundZ = geo.getZ(player.getWorldId(), reached.getX(), reached.getY(), Math.max(reached.getZ(), player.getZ()) + MAX_GROUND_ABOVE,
			reached.getZ(), player.getInstanceId());
		float z = Float.isNaN(groundZ) ? reached.getZ() : groundZ;
		World.getInstance().updatePosition(player, reached.getX(), reached.getY(), z, player.getHeading());
	}

	boolean isFalling() {
		return falling;
	}

	boolean isCreeping() {
		return creeping;
	}

	/**
	 * @return True if the ground he stood on at the last check is steeper than 44°. A place we send his own client there only makes it slide away fast
	 *         on the way to it, see {@link #slide(float)}.
	 */
	boolean isOnSlipperyGround() {
		return slope > MIN_CREEP_SLOPE;
	}

	/**
	 * Moves him one tick further if he is in the air or on ground too steep to stand on.
	 */
	State update() {
		// an aerial shackle holds him up on purpose, and dropping him would fight it, which looks like a seizure to everyone around
		if (GeoDataConfig.MODE != GeoDataConfig.Mode.ON || player.isFlying() || player.isDead() || !player.isSpawned()
			|| player.getEffectController().isAbnormalSet(AbnormalState.OPENAERIAL)) {
			if (falling) { // whatever held him up took his speed, a fall afterwards starts from a standstill
				falling = false;
				fallSpeed = 0;
				stopSliding();
			}
			return State.ON_GROUND;
		}
		if (falling) // only the ground he actually reaches ends it, checking for nearby ground would leave him hovering above it
			return fall();
		GeoService geo = GeoService.getInstance();
		float groundZ = geo.getZ(player, player.getZ() + MAX_GROUND_ABOVE, player.getZ() - MAX_GROUND_DISTANCE);
		if (!Float.isNaN(groundZ)) {
			hanging = false;
			if (!creeping && !steepStep && --ticksUntilSlopeCheck > 0) {
				standOnGround();
				return State.ON_GROUND;
			}
			ticksUntilSlopeCheck = TICKS_PER_SLOPE_CHECK;
			measureSlope(groundZ);
			if (slope > PlayableMoveController.MAX_STANDING_SLOPE && !isWedged()) {
				if (player.getMoveController().isWalkingToDestination()) { // see slide()
					steepStep = true;
					return State.ON_GROUND;
				}
				return slide(groundZ);
			}
			if (steepStep) {
				steepStep = false;
				player.getMoveController().stopFalling(groundZ);
			}
			standOnGround();
			if (isWedged())
				creeping = false;
			else
				creep(groundZ);
			return State.ON_GROUND;
		}
		boolean stepping = player.getMoveController().isMovingToDestination();
		if (hanging && !stepping) {
			if (--ticksUntilSlopeCheck > 0)
				return State.ON_GROUND;
			ticksUntilSlopeCheck = TICKS_PER_SLOPE_CHECK;
			float bottomZ = player.getZ() + COLLIDER_BOTTOM;
			if (!Float.isNaN(findLedge(bottomZ + LEDGE_TOLERANCE, bottomZ - LEDGE_TOLERANCE))) {
				standOnGround();
				return State.ON_GROUND;
			}
		}
		hanging = false;
		// the server walked him here, and on the ground only: nothing below him at all is a crack in our data, his client stands on solid ground. A
		// flight that just ended under us leaves him genuinely airborne, and there he drops like his client does
		boolean walkedByServer = System.currentTimeMillis() - player.getMoveController().getLastPositionFromClientMillis() > CLIENT_POSITION_MILLIS;
		if (walkedByServer && !player.getMoveController().isDivingFromFlight()
			&& Float.isNaN(geo.getZ(player, player.getZ(), player.getZ() - MIN_SUPPORTED_DROP)))
			return State.ON_GROUND;
		// one who runs off an edge flies on past it, one who stands still or creeps drops onto it with the cylinder
		startFalling(!stepping);
		State state = fall();
		return state == State.MOVING ? State.FALL_STARTED : state;
	}

	/**
	 * Tells everyone around that he is dropping and how fast, so that their clients animate the drop instead of standing him still wherever the last
	 * packet left him.
	 */
	void sendFallArc() {
		PacketSendUtility.broadcastToSightedPlayers(player, new SM_MOVE(player, MovementMask.ARC_MOVE, new Vector3f(hopVX, hopVY, -fallSpeed)));
	}

	private State fall() {
		// above the height he jumped from, his client keeps pulling him down like the arc of the jump, even though it took all his speed
		float gravity = this.gravity == GRAVITY && player.getZ() > takeoffZ ? PlayerMoveController.JUMP_GRAVITY : this.gravity;
		float fallDistance = fallSpeed * TICK_SECONDS + gravity * TICK_SECONDS * TICK_SECONDS / 2;
		fallSpeed += gravity * TICK_SECONDS;
		float newZ = player.getZ() - fallDistance;
		float topZ = player.getZ();
		if (hopVX != 0 || hopVY != 0)
			topZ = hop();
		float groundZ = GeoService.getInstance().getZ(player.getWorldId(), player.getX(), player.getY(), topZ, newZ, player.getInstanceId());
		// below the edge he left, the cylinder has nothing left to sit down on
		if (mayHang && fallTopZ - player.getZ() < 2 * COLLIDER_BOTTOM) {
			float ledgeZ = findLedge(player.getZ() + COLLIDER_BOTTOM, newZ + COLLIDER_BOTTOM);
			if (!Float.isNaN(ledgeZ) && (Float.isNaN(groundZ) || ledgeZ - COLLIDER_BOTTOM > groundZ)) {
				float z = ledgeZ - COLLIDER_BOTTOM;
				World.getInstance().updatePosition(player, player.getX(), player.getY(), z, player.getHeading());
				hanging = true;
				ticksUntilSlopeCheck = TICKS_PER_SLOPE_CHECK;
				land(z);
				return State.LANDED;
			}
		}
		if (Float.isNaN(groundZ)) {
			World.getInstance().updatePosition(player, player.getX(), player.getY(), newZ, player.getHeading());
			player.getMoveController().updateAirborne(newZ);
			return player.isDead() ? State.ON_GROUND : State.MOVING;
		}
		World.getInstance().updatePosition(player, player.getX(), player.getY(), groundZ, player.getHeading());
		measureSlope(groundZ);
		if (slope > PlayableMoveController.MAX_STANDING_SLOPE && !hopBlocked) { // the client does not stand him on ground this steep
			if (!sliding)
				stopStep(); // see land()
			startHop();
			player.getController().updateZone();
			return State.MOVING;
		}
		if (hopBlocked) {
			wedgedX = player.getX();
			wedgedY = player.getY();
		}
		stopSliding();
		land(groundZ);
		return State.LANDED;
	}

	private boolean isWedged() {
		return player.getX() == wedgedX && player.getY() == wedgedY;
	}

	/**
	 * Looks for an edge the bottom of his cylinder rests on: ground within its radius, between the given heights. Only ground he could stand on
	 * counts: a face too steep for that is the wall below an edge or a cliff, and the client lets him drop past it instead of holding him on it.
	 *
	 * @return The height of the highest such ground, or {@link Float#NaN} if there is none.
	 */
	private float findLedge(float zMax, float zMin) {
		GeoService geo = GeoService.getInstance();
		float ledgeZ = Float.NaN;
		for (float distance = COLLIDER_RADIUS / 2; distance <= COLLIDER_RADIUS; distance += COLLIDER_RADIUS / 2) {
			for (int i = 0; i < 8; i++) {
				double angle = i * Math.PI / 4;
				float x = player.getX() + (float) Math.cos(angle) * distance;
				float y = player.getY() + (float) Math.sin(angle) * distance;
				float z = geo.getZ(player.getWorldId(), x, y, zMax, zMin, player.getInstanceId());
				if (!Float.isNaN(z) && (Float.isNaN(ledgeZ) || z > ledgeZ) && isStandable(x, y, zMax, zMin))
					ledgeZ = z;
			}
		}
		return ledgeZ;
	}

	/**
	 * @return True if the face the ray between the given heights hits first is no steeper than {@link PlayableMoveController#MAX_STANDING_SLOPE}.
	 */
	private boolean isStandable(float x, float y, float zMax, float zMin) {
		Vector3f normal = GeoService.getInstance().getSurfaceNormal(player.getWorldId(), x, y, zMax, zMin, player.getInstanceId());
		if (normal == null || normal.getZ() <= 0)
			return false;
		float horizontal = (float) Math.sqrt(normal.getX() * normal.getX() + normal.getY() * normal.getY());
		return horizontal / normal.getZ() <= PlayableMoveController.MAX_STANDING_SLOPE;
	}

	/**
	 * Takes the slope of the ground under him from the normal of the face under his feet, like his client, which judges by the face it stands on.
	 * Samples around his feet would straddle the edge between two faces next to it and read a slope that none of them has: on a 42° face next to a 47°
	 * one he stands for his client, but would slide for us. Where the face is not known, four samples around his feet stand in for it.
	 */
	private void measureSlope(float groundZ) {
		Vector3f normal = GeoService.getInstance().getSurfaceNormal(player.getWorldId(), player.getX(), player.getY(), groundZ + SLOPE_PROBE_HEIGHT,
			groundZ - SLOPE_PROBE_HEIGHT, player.getInstanceId());
		if (normal != null && normal.getZ() > 0) {
			float horizontal = (float) Math.sqrt(normal.getX() * normal.getX() + normal.getY() * normal.getY());
			slope = horizontal / normal.getZ();
			// the normal leans the way the ground falls
			downhillX = horizontal == 0 ? 0 : normal.getX() / horizontal;
			downhillY = horizontal == 0 ? 0 : normal.getY() / horizontal;
			return;
		}
		float riseX = getRise(groundZ, 1, 0);
		float riseY = getRise(groundZ, 0, 1);
		slope = (float) Math.sqrt(riseX * riseX + riseY * riseY);
		downhillX = slope == 0 ? 0 : -riseX / slope;
		downhillY = slope == 0 ? 0 : -riseY / slope;
	}

	/**
	 * @return How much the ground rises per unit along the given axis, 0 if no sample found ground.
	 */
	private float getRise(float groundZ, int axisX, int axisY) {
		float ahead = getProbeZ(groundZ, axisX, axisY, SLOPE_PROBE_HEIGHT);
		float behind = getProbeZ(groundZ, -axisX, -axisY, SLOPE_PROBE_HEIGHT);
		if (Float.isNaN(ahead) && Float.isNaN(behind)) {
			ahead = getProbeZ(groundZ, axisX, axisY, STEEP_PROBE_HEIGHT);
			behind = getProbeZ(groundZ, -axisX, -axisY, STEEP_PROBE_HEIGHT);
		}
		if (!Float.isNaN(ahead) && !Float.isNaN(behind))
			return (ahead - behind) / (2 * SLOPE_PROBE_DISTANCE);
		if (!Float.isNaN(ahead))
			return (ahead - groundZ) / SLOPE_PROBE_DISTANCE;
		if (!Float.isNaN(behind))
			return (groundZ - behind) / SLOPE_PROBE_DISTANCE;
		return 0;
	}

	private float getProbeZ(float groundZ, int axisX, int axisY, float height) {
		float x = player.getX() + axisX * SLOPE_PROBE_DISTANCE;
		float y = player.getY() + axisY * SLOPE_PROBE_DISTANCE;
		return GeoService.getInstance().getZ(player.getWorldId(), x, y, groundZ + height, groundZ - height, player.getInstanceId());
	}

	/**
	 * Slides him down ground he cannot stand on. The client does this on its own, and while it does, the server side position stays up on the slope,
	 * which is the same desync as a target hanging in the air. To the client he is in the air all the way down, so the slide counts as a fall, and the
	 * height it ends below where he started falling is what hurts him.
	 * <p>
	 * The client does not slide him: every time he touches ground steeper than 46°, it takes all his speed and pushes him off it by the horizontal part
	 * of its normal, and he falls from there until he touches it again. On a gentle slope the hops are short and add up to a steady creep down it
	 * (0.75 units a second on 46°), on a face of 70° and more the fall carries him far down before he touches it again, often to its foot.
	 * <p>
	 * That is how the client moves him only once it wants nothing anymore, which is after it reached the end of the step we sent. Before that it keeps
	 * heading there, and stopping him would not make it want nothing: it would head for the place we stop him at instead, which lies a little off from
	 * where it has him. Wanting to move on ground steeper than 44°, it pushes him down the face with a force that grows with the speed it wants rather
	 * than with gravity, and on the way back up to that place he slides down at 3-5 units per second instead of the steady pace below. So the step runs
	 * to its end first, and only then the slide starts, the same way for both of us.
	 */
	private State slide(float groundZ) {
		if (player.getMoveController().isMovingToDestination())
			player.getMoveController().abortMove(); // tells everyone else, his own client has arrived and needs no stop
		steepStep = false;
		creeping = false;
		mayHang = false;
		gravity = GRAVITY;
		fallTopZ = player.getZ();
		startHop();
		sendFallArc(); // like a fall, everyone else only hears about it from us
		return State.FALL_STARTED;
	}

	/**
	 * Pushes him off ground too steep to stand on, as his client does when he touches it: no speed left but the horizontal part of its normal.
	 */
	private void startHop() {
		double inclination = Math.atan(slope);
		slideSpeed = SLIDE_PUSH * (float) Math.sin(inclination); // horizontal
		hopVX = downhillX * slideSpeed;
		hopVY = downhillY * slideSpeed;
		hopBlocked = false;
		fallSpeed = 0;
		falling = true;
		sliding = true;
	}

	/**
	 * Carries him one tick along the hop he is in. A wall in the way stops the hop where it stands, and so does a drop with no ground at all below it,
	 * which is a crack in our data rather than a cliff.
	 *
	 * @return The height from where to look for the ground under him.
	 */
	private float hop() {
		GeoService geo = GeoService.getInstance();
		float newX = player.getX() + hopVX * TICK_SECONDS, newY = player.getY() + hopVY * TICK_SECONDS, z = player.getZ();
		Vector3f blocked = geo.getClosestCollision(player, newX, newY, z, false, CollisionIntention.DEFAULT_COLLISIONS.getId(), IgnoreProperties.ANY_RACE);
		if (blocked.getX() != newX || blocked.getY() != newY
			|| Float.isNaN(geo.getZ(player.getWorldId(), newX, newY, z + MAX_GROUND_ABOVE, z - MIN_SUPPORTED_DROP, player.getInstanceId()))) {
			hopVX = hopVY = 0;
			hopBlocked = true;
			return z;
		}
		World.getInstance().updatePosition(player, newX, newY, z, player.getHeading());
		return z + MAX_GROUND_ABOVE; // ground at the new place may lie a little above him, he must not drop through it
	}

	/**
	 * Lets him creep down ground between 44° and 46° while no step moves him. The client does not hold a character still there: what it wants to stand
	 * loses against gravity along the slope, so he creeps until the ground gets steep enough to slide down or flat enough to stand on.
	 */
	private void creep(float groundZ) {
		if (slope <= MIN_CREEP_SLOPE || player.getMoveController().isMovingToDestination()) {
			creeping = false;
			return;
		}
		double inclination = Math.atan(slope);
		float speed = GRAVITY * (float) Math.sin(inclination) / GROUND_INERTIA;
		creeping = moveDownhill(groundZ, speed * (float) Math.cos(inclination) * TICK_SECONDS) == Move.MOVED;
	}

	private enum Move {
		MOVED,
		BLOCKED,
		NO_GROUND
	}

	/**
	 * Moves him the given horizontal distance down the slope and onto the ground there, unless something blocks the way or there is no ground to put
	 * him on.
	 */
	private Move moveDownhill(float groundZ, float distance) {
		GeoService geo = GeoService.getInstance();
		float newX = player.getX() + downhillX * distance;
		float newY = player.getY() + downhillY * distance;
		Vector3f blocked = geo.getClosestCollision(player, newX, newY, player.getZ(), false, CollisionIntention.DEFAULT_COLLISIONS.getId(),
			IgnoreProperties.ANY_RACE);
		if (blocked.getX() != newX || blocked.getY() != newY)
			return Move.BLOCKED;
		float newZ = geo.getZ(player.getWorldId(), newX, newY, groundZ + 1, groundZ - distance * slope - MAX_SLIDE_DROP, player.getInstanceId());
		if (Float.isNaN(newZ))
			return Move.NO_GROUND;
		World.getInstance().updatePosition(player, newX, newY, newZ, player.getHeading());
		player.getController().updateZone();
		return Move.MOVED;
	}

	private void stopSliding() {
		sliding = false;
		slideSpeed = 0;
		hopVX = hopVY = 0;
		hopBlocked = false;
	}

	/**
	 * Stops the step he is taking, for himself as well: the stop which goes to everyone else does not reach his own client, which would otherwise walk
	 * the step out first.
	 */
	private void stopStep() {
		player.getMoveController().abortMove();
		PacketSendUtility.sendPacket(player, new SM_MOVE(player));
	}

	private void startFalling(boolean mayHang) {
		falling = true;
		steepStep = false;
		this.mayHang = mayHang;
		fallTopZ = player.getZ();
		stopSliding();
		stopStep(); // the step which is still running would fight the fall for the position
		gravity = player.getMoveController().isDivingFromFlight() ? DIVE_GRAVITY : GRAVITY;
		// the client drops a character it just lost control over straight down from a standstill, whatever it was doing a moment earlier
		fallSpeed = 0;
		sendFallArc(); // everyone else only ever hears about the drop from us
	}

	private void land(float groundZ) {
		takeoffZ = Float.NaN;
		// on touching ground his client heads for the last place we sent him, which lies where the fall started. Wanting to move there, it keeps the
		// speed of the landing on a steep slope instead of stopping, and slides down it far faster than us; on level ground it walks him back up
		stopStep();
		falling = false;
		fallSpeed = 0;
		player.getMoveController().stopFalling(groundZ);
		player.getController().updateZone(); // he may have landed in water or anywhere else the zones care about
	}

	/**
	 * Keeps the start of the next fall at the ground he stands on, since the client reports no position while the server moves him. The first time
	 * this also settles a fall which his client had begun before it lost control, and which no move packet can end anymore.
	 */
	private void standOnGround() {
		if (groundSettled) {
			player.getMoveController().restartFalling(player.getZ());
		} else {
			groundSettled = true;
			player.getMoveController().stopFalling(player.getZ());
		}
	}
}
