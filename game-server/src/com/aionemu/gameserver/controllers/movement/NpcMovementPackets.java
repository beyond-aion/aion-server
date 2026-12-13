package com.aionemu.gameserver.controllers.movement;

import java.util.Arrays;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.NpcTimer;
import com.aionemu.gameserver.geoEngine.navigation.debug.NavigationDebug;
import com.aionemu.gameserver.geoEngine.navigation.movement.StoredPath;
import com.aionemu.gameserver.model.animations.ObjectDeleteAnimation;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.network.aion.AionServerPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_DELETE;
import com.aionemu.gameserver.network.aion.serverpackets.SM_MOVE;
import com.aionemu.gameserver.network.aion.serverpackets.SM_NPC_INFO;
import com.aionemu.gameserver.network.aion.serverpackets.SM_POSITION;
import com.aionemu.gameserver.skillengine.effect.AbnormalState;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.utils.PacketSendUtility;

/**
 * The movement packets of one NPC, with the filter in front of them. A packet is only sent when it changes something for the
 * clients: the state of the last movement packet is remembered, and a packet with the same mask and destination is left out (see {@link #isRedundant}).
 * Anything that moves the NPC for the clients by other means forgets or replaces the remembered state, so a needed packet is never left out on a wrong
 * assumption.
 */
final class NpcMovementPackets {

	private static final Logger log = LoggerFactory.getLogger(NpcMovementPackets.class);

	/**
	 * Two positions closer than this (in metres, per axis) are the same point for the packet filter.
	 */
	private static final float SAME_POINT_TOLERANCE = 0.1f;

	private final Npc owner;
	private final NpcMoveTimers timers;
	/**
	 * The state the clients were last told by a movement packet, or null when it is not known (a new NPC, a teleport, a position snapshot, a reset).
	 * Written in the work queue of the NPC only, see {@link #sendIfChanged}.
	 */
	private NpcMoveSnapshot told;
	/**
	 * True while {@link #told} is the standing state of an effect move: a stop at that spot is left out with any heading, because the clients already got
	 * the turn through the look-at packet. Cleared by a sent packet, a forget, or a walk that the stop replaces.
	 */
	private boolean headingFree;
	/**
	 * Stop packet of an aborted walk that waits for a new step, see {@link NpcMoveController#abortMoveDeferStop}, or null. The {@link NpcTimer#DEFERRED_STOP}
	 * timer sends it.
	 */
	private AionServerPacket deferredStopPacket;
	/**
	 * The state that {@link #deferredStopPacket} tells, checked by the filter when the stop is sent.
	 */
	private NpcMoveSnapshot deferredStopState;

	NpcMovementPackets(Npc owner, NpcMoveTimers timers) {
		this.owner = owner;
		this.timers = timers;
	}

	private boolean isMoveLogging() {
		return AILogger.isMoveLogging(owner);
	}

	/**
	 * The code path that called the logging method: up to six frames outside of the logging helpers, as Class.method:line joined by " < ".
	 */
	private static String callerChain() {
		StackTraceElement[] frames = Thread.currentThread().getStackTrace();
		StringBuilder chain = new StringBuilder();
		int taken = 0;
		for (StackTraceElement frame : frames) {
			if (taken == 6)
				break;
			String methodName = frame.getMethodName();
			if (methodName.equals("getStackTrace") || methodName.equals("callerChain"))
				continue;
			String className = frame.getClassName();
			String simpleClassName = className.substring(className.lastIndexOf('.') + 1);
			if (taken > 0)
				chain.append(" < ");
			chain.append(simpleClassName).append('.').append(methodName).append(':').append(frame.getLineNumber());
			taken++;
		}
		return chain.toString();
	}

	private static String formatPosition(float x, float y, float z) {
		return String.format(Locale.ROOT, "%.2f,%.2f,%.2f", x, y, z);
	}

	/**
	 * Sends a movement packet to the players who see the NPC, or to all players in range when sightedPlayersOnly is false. The packet is built by the
	 * caller at the moment the movement state is committed, and the NPC work queue keeps the calls in order.
	 */
	void send(AionServerPacket packet, boolean sightedPlayersOnly) {
		try {
			if (sightedPlayersOnly)
				PacketSendUtility.broadcastToSightedPlayers(owner, packet);
			else
				PacketSendUtility.broadcastPacket(owner, packet);
		} catch (RuntimeException e) {
			log.error("Sending movement packet for {} failed", owner, e);
		}
	}

	/**
	 * Sends a movement packet unless it tells the clients nothing new, see {@link #isRedundant}. The remembered state follows what the clients have: it
	 * changes when the packet is sent, and when a stop is left out (the clients then walk to the stop spot or stand there, so the stop state holds).
	 *
	 * @return true if the packet was sent
	 */
	private boolean sendIfChanged(AionServerPacket packet, NpcMoveSnapshot state) {
		if (told != null && isRedundant(told, state, headingFree)) {
			if (state.mask() == MovementMask.IMMEDIATE && told.mask() != MovementMask.IMMEDIATE) {
				told = state; // the clients stand at the stop spot now: the heading counts again
				headingFree = false;
			}
			return false;
		}
		send(packet, true);
		told = state;
		headingFree = false;
		return true;
	}

	/**
	 * Whether the clients already have what the packet tells. A move with the same mask and the same destination is redundant. A stop is redundant only
	 * when the clients stand at the spot, or walk to it and stop there by themselves, and the heading matches. After an effect move the heading is not
	 * compared. A stop that turns the NPC, or moves it to another spot, is otherwise always sent.
	 */
	private static boolean isRedundant(NpcMoveSnapshot told, NpcMoveSnapshot next, boolean headingFree) {
		if (next.mask() != MovementMask.IMMEDIATE)
			return told.mask() == next.mask() && isSamePoint(told, next);
		if (!isSamePoint(told, next) || (!headingFree && told.heading() != next.heading()))
			return false;
		return told.mask() == MovementMask.IMMEDIATE || stopsAtDestination(told.mask());
	}

	/**
	 * Whether a walk with this mask ends by itself at its destination. The continue bit of a route stage keeps the client walking after the goal until
	 * the next packet, so that walk needs its stop.
	 */
	private static boolean stopsAtDestination(byte mask) {
		return (mask & MovementMask.MOVE) != 0 && (mask & MovementMask.NPC_CONTINUE) == 0;
	}

	private static boolean isSamePoint(NpcMoveSnapshot a, NpcMoveSnapshot b) {
		return Math.abs(a.x() - b.x()) <= SAME_POINT_TOLERANCE && Math.abs(a.y() - b.y()) <= SAME_POINT_TOLERANCE
				&& Math.abs(a.z() - b.z()) <= SAME_POINT_TOLERANCE;
	}

	/**
	 * The state a move packet of the NPC carries now: its mask, the given heading and the destination the controller reports (see SM_MOVE).
	 */
	private NpcMoveSnapshot movementSnapshot(byte mask, byte heading) {
		CreatureMoveController<?> controller = owner.getMoveController();
		return new NpcMoveSnapshot(mask, controller.getTargetX2(), controller.getTargetY2(), controller.getTargetZ2(), heading);
	}

	/**
	 * The state of a stop of the creature now: the stop mask, and the position and heading where it stands.
	 */
	private static NpcMoveSnapshot stopSnapshot(Creature creature) {
		return new NpcMoveSnapshot(MovementMask.IMMEDIATE, creature.getX(), creature.getY(), creature.getZ(), creature.getHeading());
	}

	private void logLeftOut(String kind, NpcMoveSnapshot state) {
		if (isMoveLogging()) {
			AILogger.moveinfo(owner, "PACKET " + kind + " LEFT OUT, the clients have this state: mask=0x" + Integer.toHexString(state.mask() & 0xFF) + " pos="
					+ formatPosition(state.x(), state.y(), state.z()) + " heading=" + (state.heading() & 0xFF));
		}
	}

	void sendStartMove() {
		NpcMoveSnapshot state = movementSnapshot(owner.getMoveController().getMovementMask(), owner.getHeading());
		if (!sendIfChanged(new SM_MOVE(owner), state)) {
			logLeftOut("STARTMOVE", state);
			return;
		}
		if (isMoveLogging()) {
			AILogger.moveinfo(owner, "PACKET STARTMOVE t=" + System.currentTimeMillis() + " pos=" + formatPosition(owner.getX(), owner.getY(), owner.getZ()) + " by=" + callerChain());
		}
	}

	/**
	 * Sends the stop of the creature now, unless the clients already have it. The stop state must be set before the call: the stop mask is read from the controller.
	 */
	void sendStop(Creature creature) {
		sendStopState(new SM_MOVE(creature), stopSnapshot(creature));
	}

	private void sendStopState(AionServerPacket stop, NpcMoveSnapshot state) {
		if (!sendIfChanged(stop, state)) {
			logLeftOut("STOP", state);
			return;
		}
		if (isMoveLogging()) {
			AILogger.moveinfo(owner, "PACKET STOP t=" + System.currentTimeMillis() + " pos=" + formatPosition(state.x(), state.y(), state.z()) + " heading=" + (state.heading() & 0xFF)
					+ " by=" + callerChain());
		}
	}

	void sendPositionSnapshot(boolean sightedPlayersOnly) {
		// the snapshot puts the NPC where the server has it; a walk the client still has may go on, so nothing sent before is known any more
		forgetSentMovement();
		send(new SM_POSITION(owner), sightedPlayersOnly);
		if (isMoveLogging()) {
			AILogger.moveinfo(owner, "PACKET POSITION t=" + System.currentTimeMillis() + " pos=" + formatPosition(owner.getX(), owner.getY(), owner.getZ()) + " by=" + callerChain());
		}
	}

	/**
	 * After a teleport the players who see the NPC get the delete packet and then the NPC info at the new position, the way a new sighting is shown. The NPC
	 * stays spawned on the server; only the packets are sent.
	 */
	void sendReappearance() {
		forgetSentMovement();
		owner.getKnownList().forEachPlayer(player -> {
			PacketSendUtility.sendPacket(player, new SM_DELETE(owner, ObjectDeleteAnimation.NONE));
			PacketSendUtility.sendPacket(player, new SM_NPC_INFO(owner, player));
		});
		if (isMoveLogging()) {
			AILogger.moveinfo(owner, "PACKET REAPPEAR t=" + System.currentTimeMillis() + " pos=" + formatPosition(owner.getX(), owner.getY(), owner.getZ()) + " by=" + callerChain());
		}
	}

	void sendStepStart(MoveStep next, byte packetHeading, StoredPath remainingPath) {
		NpcMoveSnapshot state = movementSnapshot(next.mask(), packetHeading);
		boolean sent = sendIfChanged(new SM_MOVE(owner, next.mask(), packetHeading), state);
		if (isMoveLogging()) {
			if (next.arc() != null) {
				NavigationDebug.renderNpcPath(owner, curveWithRemainingPath(next.arc(), remainingPath));
			}
			long now = System.currentTimeMillis();
			float[] stepEnd = next.end();
			float[] look = next.look();
			AILogger.moveinfo(owner, (sent ? "PACKET START" : "PACKET START LEFT OUT, the clients have this state") + " t=" + now + " pos=" + formatPosition(owner.getX(), owner.getY(), owner.getZ())
					+ " end=" + formatPosition(stepEnd[0], stepEnd[1], stepEnd[2]) + " look=" + formatPosition(look[0], look[1], look[2])
					+ " mask=0x" + Integer.toHexString(next.mask() & 0xFF) + " heading=" + (next.heading() & 0xFF)
					+ " durationMs=" + (next.dueMs() - now) + " speed=" + owner.getGameStats().getMovementSpeedFloat() + " by=" + callerChain());
		}
	}

	void logStepCut(MoveStep running) {
		if (!isMoveLogging() || running == null)
			return;
		long now = System.currentTimeMillis();
		if (now < running.dueMs()) {
			float[] stepEnd = running.end();
			AILogger.moveinfo(owner, "STEP CUT remainingMs=" + (running.dueMs() - now) + " pos=" + formatPosition(owner.getX(), owner.getY(), owner.getZ())
					+ " stepEnd=" + formatPosition(stepEnd[0], stepEnd[1], stepEnd[2]) + " by=" + callerChain());
		}
	}

	String describeMovementBlock() {
		int movementBlockingAbnormals = owner.getEffectController().getAbnormals() & AbnormalState.CANT_MOVE_STATE.getId();
		StringBuilder reason = new StringBuilder("abnormals=0x")
				.append(Integer.toHexString(movementBlockingAbnormals));
		if (movementBlockingAbnormals != 0) {
			reason.append(", effects=[");
			boolean first = true;
			for (Effect effect : owner.getEffectController().getAbnormalEffects()) {
				int effectAbnormals = effect.getAbnormals() & AbnormalState.CANT_MOVE_STATE.getId();
				if (effectAbnormals == 0)
					continue;
				if (!first)
					reason.append(", ");
				reason.append("skill=").append(effect.getSkillId())
						.append(" stack=").append(effect.getStack())
						.append(" mask=0x").append(Integer.toHexString(effectAbnormals));
				first = false;
			}
			reason.append(']');
		}
		if (owner.getCastingSkill() != null)
			reason.append(", castingSkill=").append(owner.getCastingSkill().getSkillId());
		return reason.toString();
	}

	/**
	 * Holds the stop of an aborted walk until {@link #sendDeferredStop} runs, or until a step or a reset takes it over. The stop is built now, so it carries the
	 * position of this moment; the filter decides when it is sent.
	 */
	void deferStop(Creature creature, long maxDelayMs) {
		deferredStopPacket = new SM_MOVE(creature);
		deferredStopState = stopSnapshot(creature);
		timers.schedule(NpcTimer.DEFERRED_STOP, maxDelayMs, this::sendDeferredStop);
	}

	/**
	 * Runs when a deferred stop is due: sends it unless a newer deferred stop or a cancel has replaced it.
	 */
	private void sendDeferredStop() {
		if (deferredStopPacket == null)
			return;
		AionServerPacket stop = deferredStopPacket;
		NpcMoveSnapshot state = deferredStopState;
		deferredStopPacket = null;
		deferredStopState = null;
		if (!owner.isSpawned() || owner.isDead())
			return;
		sendStopState(stop, state);
	}

	/**
	 * Drops the deferred stop without sending it, because a new stop or a new step takes its place.
	 */
	void dropDeferredStop() {
		timers.cancel(NpcTimer.DEFERRED_STOP);
		deferredStopPacket = null;
		deferredStopState = null;
	}

	/**
	 * Sends the deferred stop at once, so that a reset does not lose it.
	 */
	void flushDeferredStop() {
		if (deferredStopPacket != null && owner.isSpawned() && !owner.isDead())
			sendStopState(deferredStopPacket, deferredStopState);
		dropDeferredStop();
	}

	/**
	 * Forgets what the clients were told: the next movement packet is sent, whatever it tells. Used after a change of the position or the movement that the
	 * clients get by other means, such as a teleport, a forced move or a reset.
	 */
	void forgetSentMovement() {
		told = null;
		headingFree = false;
	}

	/**
	 * An effect moved the NPC without a movement packet: the clients stand where the skill result put them. The NPC counts as standing at its new position
	 * with any heading, so a later stop there is left out until a movement packet is sent. A later walk is sent as usual.
	 */
	void rememberStandingAfterEffect() {
		told = stopSnapshot(owner);
		headingFree = true;
	}

	private static float[][] curveWithRemainingPath(ArcPath arc, StoredPath path) {
		float[][] curve = arc.debugVertices();
		if (path == null || path.index() + 1 >= path.points().length) {
			return curve;
		}
		int nextWaypoint = path.index() + 1; // The current waypoint is already the curve's last point.
		int remaining = path.points().length - nextWaypoint;
		float[][] points = Arrays.copyOf(curve, curve.length + remaining);
		System.arraycopy(path.points(), nextWaypoint, points, curve.length, remaining);
		return points;
	}
}
