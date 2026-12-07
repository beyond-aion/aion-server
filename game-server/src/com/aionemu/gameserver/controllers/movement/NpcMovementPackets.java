package com.aionemu.gameserver.controllers.movement;

import java.util.Arrays;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.NpcTimer;
import com.aionemu.gameserver.geoEngine.navigation.debug.NavigationDebug;
import com.aionemu.gameserver.geoEngine.navigation.movement.StoredPath;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.network.aion.AionServerPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_MOVE;
import com.aionemu.gameserver.network.aion.serverpackets.SM_POSITION;
import com.aionemu.gameserver.skillengine.effect.AbnormalState;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.utils.PacketSendUtility;

final class NpcMovementPackets {

	private static final Logger log = LoggerFactory.getLogger(NpcMovementPackets.class);

	private final Npc owner;
	private final NpcMoveTimers timers;
	/**
	 * Stop packet of an aborted walk that waits for a new step, see {@link NpcMoveController#abortMoveDeferStop}, or null. The {@link NpcTimer#DEFERRED_STOP}
	 * timer sends it.
	 */
	private AionServerPacket deferredStopPacket;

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

	void sendStartMove() {
		send(new SM_MOVE(owner), true);
		if (isMoveLogging()) {
			AILogger.moveinfo(owner, "PACKET STARTMOVE t=" + System.currentTimeMillis() + " pos=" + formatPosition(owner.getX(), owner.getY(), owner.getZ()) + " by=" + callerChain());
		}
	}

	AionServerPacket buildStopPacket(Creature creature) {
		if (isMoveLogging()) {
			AILogger.moveinfo(owner, "PACKET STOP t=" + System.currentTimeMillis() + " pos=" + formatPosition(creature.getX(), creature.getY(), creature.getZ()) + " heading=" + (creature.getHeading() & 0xFF) + " by=" + callerChain());
		}
		return new SM_MOVE(creature);
	}

	void sendPositionSnapshot(boolean sightedPlayersOnly) {
		send(new SM_POSITION(owner), sightedPlayersOnly);
		if (isMoveLogging()) {
			AILogger.moveinfo(owner, "PACKET POSITION t=" + System.currentTimeMillis() + " pos=" + formatPosition(owner.getX(), owner.getY(), owner.getZ()) + " by=" + callerChain());
		}
	}

	void sendStepStart(MoveStep next, byte packetHeading, StoredPath remainingPath) {
		send(new SM_MOVE(owner, next.mask(), packetHeading), true);
		if (isMoveLogging()) {
			if (next.arc() != null) {
				NavigationDebug.renderNpcPath(owner, curveWithRemainingPath(next.arc(), remainingPath));
			}
			long now = System.currentTimeMillis();
			float[] stepEnd = next.end();
			float[] look = next.look();
			AILogger.moveinfo(owner, "PACKET START t=" + now + " pos=" + formatPosition(owner.getX(), owner.getY(), owner.getZ())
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
	 * Holds the stop of an aborted walk until {@link #sendDeferredStop} runs, or until a step or a reset takes it over.
	 */
	void deferStop(AionServerPacket stop, long maxDelayMs) {
		deferredStopPacket = stop;
		timers.schedule(NpcTimer.DEFERRED_STOP, maxDelayMs, this::sendDeferredStop);
	}

	/**
	 * Runs when a deferred stop is due: sends it unless a newer deferred stop or a cancel has replaced it.
	 */
	private void sendDeferredStop() {
		if (deferredStopPacket == null)
			return;
		AionServerPacket stop = deferredStopPacket;
		deferredStopPacket = null;
		if (!owner.isSpawned() || owner.isDead())
			return;
		send(stop, true);
	}

	/**
	 * Drops the deferred stop without sending it, because a new stop or a new step takes its place.
	 */
	void dropDeferredStop() {
		timers.cancel(NpcTimer.DEFERRED_STOP);
		deferredStopPacket = null;
	}

	/**
	 * Sends the deferred stop at once, so that a reset does not lose it.
	 */
	void flushDeferredStop() {
		if (deferredStopPacket != null && owner.isSpawned() && !owner.isDead())
			send(deferredStopPacket, true);
		dropDeferredStop();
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
