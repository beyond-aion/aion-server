package com.aionemu.gameserver.controllers;

import com.aionemu.gameserver.model.EmotionType;
import com.aionemu.gameserver.model.actions.PlayerMode;
import com.aionemu.gameserver.model.gameobjects.player.CustomPlayerState;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.model.gameobjects.state.FlyState;
import com.aionemu.gameserver.model.geometry.Point3D;
import com.aionemu.gameserver.model.templates.flypath.FlightPath;
import com.aionemu.gameserver.model.templates.flypath.FlyPathEntry;
import com.aionemu.gameserver.network.aion.serverpackets.SM_BLINK;
import com.aionemu.gameserver.network.aion.serverpackets.SM_EMOTION;
import com.aionemu.gameserver.network.aion.serverpackets.SM_POSITION;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.services.RecallService;
import com.aionemu.gameserver.services.RecallService.CancelReason;
import com.aionemu.gameserver.skillengine.effect.AbnormalState;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.audit.AuditLogger;
import com.aionemu.gameserver.world.World;

/**
 * @author ATracer
 */
public class FlyController {

	private static final long FLY_REUSE_TIME = 10000;
	// A glide needs more speed than this to start.
	private static final float MIN_GLIDE_SPEED = 5.999f;
	// The client approaches the entry point at its current speed. This server timeout only expires unconfirmed requests.
	private static final long WINDSTREAM_ENTRY_TIMEOUT = 5000;
	// Retail allows landing within 85 m. A smaller radius prevents early exits from locked paths.
	private static final float MAX_WINDSTREAM_LANDING_DISTANCE = 30;
	private static final long WINDSTREAM_BLINK_TIMEOUT = 2000;
	private final Player player;
	private volatile WindstreamEntry pendingWindstream;
	private volatile Point3D windstreamOrigin;
	private volatile long windstreamBlinkUntil;

	record WindstreamEntry(int id, int progress, long expiresAt) {

		boolean matches(int id, int progress, long now) {
			return this.id == id && this.progress == progress && now <= expiresAt;
		}
	}

	public FlyController(Player player) {
		this.player = player;
	}

	public void onStopGliding() {
		if (player.isInGlidingState()) {
			player.unsetFlyState(FlyState.GLIDING);
			player.unsetState(CreatureState.GLIDING);
			if (!player.isInFlyState(FlyState.FLYING)) {
				pendingWindstream = null;
				player.getMoveController().setDivingFromFlight(); // he is left in the air, where his client drops him just as fast as after a flight
				player.getLifeStats().triggerFpRestore();
			} else {
				player.getLifeStats().triggerFpReduce();
			}
			player.getGameStats().updateStatsAndSpeedVisually();
		}
	}

	/**
	 * Ends the glide on the server's own account, like when an effect takes control over him, and tells his client and everyone around: unlike a
	 * glide his client ended itself, nobody would know otherwise.
	 */
	public void stopGlidingByServer() {
		if (!player.isInGlidingState())
			return;
		onStopGliding();
		PacketSendUtility.broadcastToSightedPlayers(player, new SM_EMOTION(player, EmotionType.STOP_GLIDE), true);
	}

	/**
	 * Ends the glide if he became too slow for it. Looked at whenever an effect set an abnormal state on him.
	 */
	public void stopGlidingIfTooSlow() {
		if (player.isInGlidingState() && player.getGameStats().getMovementSpeedFloat() <= MIN_GLIDE_SPEED)
			stopGlidingByServer();
	}

	/**
	 * Called for every move of the player once the position was taken over, not just for glide moves: a gliding player can cross the border of
	 * a flight area on any packet, and the client expects the free flight to end at that moment.
	 */
	public void onMove() {
		if (player.isInGlidingState() && player.isInFlyingState() && !player.isInCustomState(CustomPlayerState.FREE_FLY_MODE)
			&& !player.getWorldMapInstance().isInsideFlyZone(player.getX(), player.getY(), player.getZ()))
			switchToNormalGlide();
	}

	/**
	 * @return True if the player is in free flight and the given position is outside the flight areas of the world.
	 */
	public boolean isFlyingOutOfFlyZone(float x, float y, float z) {
		return player.isInFlyingState() && !player.getWorldMapInstance().isInsideFlyZone(x, y, z);
	}

	/**
	 * Ends free flight but keeps the glide, the way a gliding player who leaves a flight area is handled: the client gets S_ACTION 48 and the
	 * stats update, keeps gliding and can finish the landing anywhere.
	 */
	private void switchToNormalGlide() {
		player.unsetFlyState(FlyState.FLYING);
		player.unsetState(CreatureState.FLYING);
		player.getGameStats().updateStatsAndSpeedVisually();
		PacketSendUtility.broadcastToSightedPlayers(player, new SM_EMOTION(player, EmotionType.STOP_FLY), true);
	}

	/**
	 * Ends flying 1) by CM_EMOTION (pageDown or fly button press) 2) from server side during teleport (abyss gates should not break flying) 3)
	 * when FP is decreased to 0
	 */
	public void endFly(boolean broadcastPacket) {
		endFlight(broadcastPacket, false);
	}

	public void forceEndFlight() {
		boolean flying = player.isInFlyingState();
		boolean gliding = player.isInGlidingState();
		if (flying || gliding)
			endFlight(flying, gliding);
	}

	private void endFlight(boolean sendLand, boolean sendStopGlide) {
		pendingWindstream = null;
		windstreamOrigin = null;
		if (player.isFlying()) // his client drops him much faster than someone who fell on foot
			player.getMoveController().setDivingFromFlight();
		player.unsetFlyState(FlyState.FLYING);
		player.unsetFlyState(FlyState.GLIDING);
		player.unsetState(CreatureState.FLYING);
		player.unsetState(CreatureState.GLIDING);
		player.unsetState(CreatureState.FLOATING_CORPSE);
		player.setFlightPath(null);
		player.getMoveController().restartFalling(player.getZ());
		player.getGameStats().updateStatsAndSpeedVisually();

		if (player.isSpawned()) {
			if (sendLand)
				PacketSendUtility.broadcastToSightedPlayers(player, new SM_EMOTION(player, EmotionType.LAND), true);
			if (sendStopGlide)
				PacketSendUtility.broadcastToSightedPlayers(player, new SM_EMOTION(player, EmotionType.STOP_GLIDE), true);
		}
		player.getLifeStats().triggerFpRestore();
	}

	/**
	 * This method is called to start flying (called by CM_EMOTION when pageUp or pressed fly button, on revive or after teleport in some cases)
	 * 
	 * @param broadcastPacket
	 *          - notify the players client, and all players in range that he started flying
	 * @param ignoreFlightCooldown
	 *          - if true, this will skip cooldown check and not set a new cooldown
	 * @return False if the player could not start flying due to some restriction, true otherwise (this method does not consider if the player was
	 *         already flying).
	 */
	public boolean startFly(boolean broadcastPacket, boolean ignoreFlightCooldown) {
		if (!canFly(player))
			return false;
		if (!ignoreFlightCooldown) {
			if (player.getFlyReuseTime() > System.currentTimeMillis()) {
				AuditLogger.log(player, "possibly using fly cooldown hack. Left cooldown time: " + ((player.getFlyReuseTime() - System.currentTimeMillis()) / 1000) + "s");
				return false;
			}
			startFlightCooldown();
		}
		player.setFlyState(FlyState.FLYING);
		player.setState(CreatureState.FLYING);
		if (player.isInPlayerMode(PlayerMode.RIDE)) {
			player.setState(CreatureState.FLOATING_CORPSE);
		}
		player.getLifeStats().triggerFpReduce();
		player.getGameStats().updateStatsAndSpeedVisually();

		if (broadcastPacket)
			PacketSendUtility.broadcastToSightedPlayers(player, new SM_EMOTION(player, EmotionType.FLY), true);
		return true;
	}

	private void startFlightCooldown() {
		player.setFlyReuseTime(System.currentTimeMillis() + FLY_REUSE_TIME - 100);
	}

	private static boolean canFly(Player player) {
		if (player.isUsingFlightTransporterOrWindstream())
			return false;
		if (!player.getCommonData().isDaeva()) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_GLIDE_ONLY_DEVA_CAN());
			return false;
		}
		if (!player.isInCustomState(CustomPlayerState.FREE_FLY_MODE) && !player.isInsideFlyZone()) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_FLYING_FORBIDDEN_HERE());
			return false;
		}
		if (player.getTransformModel().cantFly()) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_FLY_CANNOT_FLY_POLYMORPH_STATUS());
			return false;
		}
		if (player.getEffectController().isAbnormalSet(AbnormalState.NOFLY)) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_CANT_FLY_NOW_DUE_TO_NOFLY());
			return false;
		}
		return player.getStore() == null;
	}

	/**
	 * Switching to glide mode (called by CM_MOVE with VALIDATE_GLIDE movement type) 1) from standing state 2) from flying state If from stand to glide
	 * - start fp reduce + emotions/stats if from fly to glide - only emotions/stats
	 */
	public boolean switchToGliding() {
		if (player.isInGlidingState() || player.isUsingFlightTransporterOrWindstream())
			return false;
		if (!canGlide(player)) {
			// the client starts a glide on its own when it cannot fly, so close the wings instead of only refusing
			PacketSendUtility.broadcastToSightedPlayers(player, new SM_EMOTION(player, EmotionType.STOP_GLIDE), true);
			if (!canFlyAtAll(player) && player.isFlying())
				endFly(true);
			return false;
		}
		startFlightCooldown();
		player.setFlyState(FlyState.GLIDING);
		player.setState(CreatureState.GLIDING);
		player.getLifeStats().triggerFpReduce();
		player.getGameStats().updateStatsAndSpeedVisually();
		return true;
	}

	/**
	 * A final glide move can still arrive while the client aligns with the path. Keep normal movement and FP consumption until it confirms entry.
	 */
	public void prepareWindstream(int id, int progress) {
		cancelWindstreamConflicts();
		pendingWindstream = new WindstreamEntry(id, progress, System.currentTimeMillis() + WINDSTREAM_ENTRY_TIMEOUT);
	}

	private void cancelWindstreamConflicts() {
		player.unsetPlayerMode(PlayerMode.RIDE);
		// Retail keeps the summon request. Cancel it so accepting a recall cannot pull the player off the path.
		RecallService.getInstance().cancel(player, CancelReason.CANCELLED);
	}

	public boolean enterWindstream(int id, int progress) {
		WindstreamEntry entry = pendingWindstream;
		pendingWindstream = null;
		if (entry == null || !entry.matches(id, progress, System.currentTimeMillis()))
			return false;
		if (player.isUsingFlightTransporterOrWindstream() || !player.isFlying() || !canFlyAtAll(player))
			return false;

		// A mount or summon request can arrive while the player is still approaching the path.
		cancelWindstreamConflicts();
		windstreamOrigin = new Point3D(player.getX(), player.getY(), player.getZ());
		player.setFlightPath(new FlightPath(FlightPath.Type.WINDSTREAM, id, progress));
		player.unsetState(CreatureState.ACTIVE);
		player.unsetState(CreatureState.GLIDING);
		player.setState(CreatureState.FLYING);
		player.unsetFlyState(FlyState.GLIDING);
		player.unsetFlyState(FlyState.FLYING);
		player.getLifeStats().triggerFpRestore();
		return true;
	}

	public boolean canLandFromWindstream() {
		FlyPathEntry path = player.getFlightPathTemplate();
		return path != null && path.isWindstream() && path.getEndWorldId() == player.getWorldId()
			&& player.getFlightPath().hasReachedEnd(path.getTimeInMs())
			&& PositionUtil.isInRange(player, path.getEndX(), path.getEndY(), path.getEndZ(), MAX_WINDSTREAM_LANDING_DISTANCE);
	}

	/**
	 * Retail returns the player to the start of the route on any normal move. Wait until the flight is due to end and
	 * return to the entry point so players who join halfway cannot use the windstream to travel backwards.
	 */
	public void recoverWindstream() {
		FlightPath flight = player.getFlightPath();
		FlyPathEntry path = player.getFlightPathTemplate();
		Point3D origin = windstreamOrigin;
		if (origin == null || flight == null || path == null || path.getStartWorldId() != player.getWorldId() || !player.isSpawned())
			return;
		if (!flight.hasFlightTimeElapsed(path.getTimeInMs()))
			return;

		player.getMoveController().abortMove();
		World.getInstance().updatePosition(player, origin.getX(), origin.getY(), origin.getZ(), player.getHeading());
		leaveWindstream(false);
		// Check the next move against the corrected position, not the last point on the windstream.
		player.getMoveController().onMoveFromClient();
		player.getController().onMove();
		PacketSendUtility.broadcastPacket(player, new SM_EMOTION(player, EmotionType.WINDSTREAM_EXIT), true);
		PacketSendUtility.broadcastToSightedPlayers(player, new SM_POSITION(player));
		// Discard moves sent before the client saw the correction. A missing acknowledgement must not block movement indefinitely.
		windstreamBlinkUntil = System.currentTimeMillis() + WINDSTREAM_BLINK_TIMEOUT;
		PacketSendUtility.sendPacket(player,
			new SM_BLINK(origin.getX(), origin.getY(), origin.getZ(), player.getHeading(), SM_BLINK.BlinkReason.IN_PATH_FLIGHT));
	}

	public boolean isAwaitingWindstreamBlink() {
		return windstreamBlinkUntil != 0 && System.currentTimeMillis() < windstreamBlinkUntil;
	}

	public void onBlinkConfirmed() {
		windstreamBlinkUntil = 0;
	}

	/**
	 * Retail allows a manual glide exit even when flight is blocked. Enforce flight restrictions here so the client cannot force a glide.
	 *
	 * @return true if the player starts gliding
	 */
	public boolean leaveWindstream(boolean glideExit) {
		windstreamOrigin = null;
		boolean gliding = glideExit && canFlyAtAll(player);
		player.unsetState(CreatureState.FLYING);
		player.unsetFlyState(FlyState.FLYING);
		player.unsetFlyState(FlyState.GLIDING);
		player.setState(CreatureState.ACTIVE);
		player.setFlightPath(null);
		player.getMoveController().restartFalling(player.getZ());
		if (gliding) {
			startFlightCooldown(); // The client shows a fresh cooldown on a glide exit.
			player.setFlyState(FlyState.GLIDING);
			player.setState(CreatureState.GLIDING);
			player.getLifeStats().triggerFpReduce();
		} else // the client clears the cooldown when falling out of the windstream path (e.g. by closing wings)
			player.setFlyReuseTime(0);
		player.getGameStats().updateStatsAndSpeedVisually();
		return gliding;
	}

	/**
	 * @return false if the player cannot fly at all: a form that cannot fly or a NOFLY effect
	 */
	private static boolean canFlyAtAll(Player player) {
		return !player.getTransformModel().cantFly() && !player.getEffectController().isAbnormalSet(AbnormalState.NOFLY);
	}

	private static boolean canGlide(Player player) {
		if (!player.getCommonData().isDaeva()) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_GLIDE_ONLY_DEVA_CAN());
			return false;
		}
		if (!canFlyAtAll(player)) {
			PacketSendUtility.sendPacket(player, player.getTransformModel().cantFly() ? SM_SYSTEM_MESSAGE.STR_GLIDE_CANNOT_GLIDE_POLYMORPH_STATUS()
				: SM_SYSTEM_MESSAGE.STR_GLIDE_CANNOT_GLIDE_ABNORMAL_STATUS());
			return false;
		}
		if (!player.canPerformMove() || player.getEffectController().isInAnyAbnormalState(AbnormalState.CANT_GLIDE)) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_GLIDE_CANNOT_GLIDE_ABNORMAL_STATUS());
			return false;
		}
		if (player.getGameStats().getMovementSpeedFloat() <= MIN_GLIDE_SPEED) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_GLIDE_NOT_ENOUGH_SPEED_FOR_GLIDE());
			return false;
		}
		if (!player.isFlying() && player.getFlyReuseTime() > System.currentTimeMillis()) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_FLYING_TIME_NOT_READY());
			return false;
		}
		return true;
	}
}
