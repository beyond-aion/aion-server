package com.aionemu.gameserver.network.aion.clientpackets;

import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.EmotionType;
import com.aionemu.gameserver.model.actions.PlayerMode;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.geometry.Point3D;
import com.aionemu.gameserver.model.templates.flypath.FlightPath;
import com.aionemu.gameserver.model.templates.flypath.FlyPathEntry;
import com.aionemu.gameserver.model.templates.flypath.WindstreamState;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_EMOTION;
import com.aionemu.gameserver.network.aion.serverpackets.SM_TRANSFORM;
import com.aionemu.gameserver.network.aion.serverpackets.SM_WINDSTREAM;
import com.aionemu.gameserver.questEngine.QuestEngine;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.services.RecallService;
import com.aionemu.gameserver.services.RecallService.CancelReason;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.audit.AuditLogger;

public class CM_WINDSTREAM extends AionClientPacket {

	/**
	 * Allowed distances between the player and the point of the windstream path the client wants to enter or leave at.
	 */
	private static final float MAX_ENTRY_DISTANCE = 45, MAX_GLIDE_EXIT_DISTANCE = 50, MAX_EXIT_DISTANCE = 30;
	private static final float MAX_BOOST_START_DISTANCE = 30, MAX_BOOST_END_DISTANCE = 50;
	private int teleportId;
	private int progress;
	private WindstreamState state;

	@Override
	protected void readImpl() {
		teleportId = readD();
		progress = readD();
		int stateId = readD();
		state = WindstreamState.getById(stateId);
		if (state == null)
			LoggerFactory.getLogger(CM_WINDSTREAM.class).warn("Unknown Windstream state #{} was sent from {}", stateId,
				getConnection().getActivePlayer().getPosition());
	}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();
		if (state == null)
			return;
		switch (state) {
			case ENTER -> {
				// the client asks to enter before its move packet with the flight or glide state arrives and repeats the request until it succeeds
				if (player.isUsingFlightTransporterOrWindstream() || !player.isFlying()) {
					sendPacket(new SM_WINDSTREAM(state, false));
					return;
				}
				if (!canEnter(player)) {
					AuditLogger.log(player, "tried to enter windstream " + teleportId + " at " + progress + " from " + player.getPosition());
					sendPacket(new SM_WINDSTREAM(state, false));
					return;
				}
				player.unsetPlayerMode(PlayerMode.RIDE);
				// unlike retail, which keeps it, a pending summon request is cancelled since accepting it would pull the player off the path mid-flight
				RecallService.getInstance().cancel(player, CancelReason.CANCELLED);
				player.getFlyController().prepareWindstream(teleportId, progress);
			}
			case ENTERED -> {
				if (!canEnter(player) || !player.getFlyController().enterWindstream(teleportId, progress)) {
					sendPacket(new SM_WINDSTREAM(state, false));
					return;
				}
				PacketSendUtility.broadcastPacket(player, new SM_EMOTION(player, EmotionType.WINDSTREAM, teleportId, progress), true);
				// The action starts the path animation, but only the status tells the client that free flight has ended.
				player.getGameStats().updateStatsVisually();
				QuestEngine.getInstance().onEnterWindStream(new QuestEnv(null, player, 0), teleportId);
			}
			case LEAVE_GLIDING, LEAVE -> {
				boolean glideExit = state == WindstreamState.LEAVE_GLIDING;
				if (!canUsePathPoint(player, glideExit ? MAX_GLIDE_EXIT_DISTANCE : MAX_EXIT_DISTANCE)) {
					AuditLogger.log(player, "tried to leave windstream " + teleportId + " at " + progress + " from " + player.getPosition());
					sendPacket(new SM_WINDSTREAM(state, false));
					return;
				}
				boolean gliding = player.getFlyController().leaveWindstream(glideExit);
				PacketSendUtility.broadcastPacket(player, new SM_EMOTION(player, gliding ? EmotionType.WINDSTREAM_END : EmotionType.WINDSTREAM_EXIT), true);
				if (glideExit && !gliding)
					// the client force starts a glide on this exit, so the wings have to be closed or it keeps gliding while the server drops him
					player.getFlyController().endFly(true);
				if (player.isTransformed()) // send sm_transform if player is transformed
					PacketSendUtility.broadcastPacketAndReceive(player, new SM_TRANSFORM(player));
			}
			case LEFT, RESET -> {
			}
			case START_BOOST, END_BOOST -> {
				boolean start = state == WindstreamState.START_BOOST;
				FlightPath flight = player.getFlightPath();
				if (!canUsePathPoint(player, start ? MAX_BOOST_START_DISTANCE : MAX_BOOST_END_DISTANCE)
					|| !(start ? flight.startBoost(progress) : flight.endBoost(progress))) {
					sendPacket(new SM_WINDSTREAM(state, false));
					return;
				}
				PacketSendUtility.broadcastPacket(player, new SM_EMOTION(player, start ? EmotionType.WINDSTREAM_START_BOOST : EmotionType.WINDSTREAM_END_BOOST),
					true);
			}
		}
		sendPacket(new SM_WINDSTREAM(state, true));
	}

	private boolean canEnter(Player player) {
		FlyPathEntry path = DataManager.FLY_PATH.getPathTemplate(teleportId / 1000);
		if (path == null || !path.isWindstream() || path.getStartWorldId() != player.getWorldId())
			return false;
		if (progress < 0 || progress > path.getTimeInMs() || !path.canEnterWindstream(progress))
			return false;
		Point3D entry = path.getWindstreamPosition(progress);
		return PositionUtil.isInRange(player, entry.getX(), entry.getY(), entry.getZ(), MAX_ENTRY_DISTANCE);
	}

	private boolean canUsePathPoint(Player player, float maxDistance) {
		if (!player.isUsingFlightPath(FlightPath.Type.WINDSTREAM) || player.getFlightPath().getId() != teleportId)
			return false;
		FlyPathEntry path = player.getFlightPathTemplate();
		FlightPath flight = player.getFlightPath();
		if (path == null || !path.isWindstream() || path.getStartWorldId() != player.getWorldId() || !flight.isProgressReachable(progress))
			return false;
		int boostedProgress = progress + flight.getBoostGain(progress);
		if ((state == WindstreamState.LEAVE || state == WindstreamState.LEAVE_GLIDING) && !path.canLeaveWindstream(boostedProgress))
			return false;
		Point3D point = path.getWindstreamPosition(boostedProgress);
		return PositionUtil.isInRange(player, point.getX(), point.getY(), point.getZ(), maxDistance);
	}

}
