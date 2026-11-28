package com.aionemu.gameserver.utils.audit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.configs.main.LoggingConfig;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.stats.container.StatEnum;
import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.utils.audit.MotionAuditTrail.*;

/**
 * Audit entries of the motion gates. They are heuristics that a lagging honest client can trip, so they never punish, and each comes with the state
 * of the player and, at most every {@link #TRAIL_DUMP_INTERVAL_MILLIS}, the events that led to it in a separate log.
 */
public class MotionAudit {

	private static final Logger log = LoggerFactory.getLogger("MOTION_AUDIT_LOG");
	private static final long TRAIL_DUMP_INTERVAL_MILLIS = 10000;
	/** A jump this recent is named in an entry, since landing cuts the animation and the client then sends its next action early */
	private static final long RECENT_JUMP_MILLIS = 3000;

	public static void recordCast(Player player, int skillId, int castMillis, int clientHitTime, int hitTime, long nextSkillInMillis,
		long nextAutoAttackInMillis) {
		record(player, new Cast(skillId, castMillis, clientHitTime, hitTime, nextSkillInMillis, nextAutoAttackInMillis));
	}

	public static void recordSkillTooEarly(Player player, int skillId, long tooEarlyMillis, int previousSkillId) {
		record(player, new SkillTooEarly(skillId, tooEarlyMillis, previousSkillId));
	}

	/**
	 * @param intervalMillis
	 *          Time since the previous auto attack, -1 for the first one
	 * @param animation
	 *          The number of the attack animation the client says it played, or 0 if unknown
	 */
	public static void recordAutoAttack(Player player, long intervalMillis, long headStartMillis, int clientHitTime, int hitTime, int animation,
		double distance) {
		record(player, new AutoAttack(intervalMillis, headStartMillis, clientHitTime, hitTime, animation, distance));
	}

	public static void recordAutoAttackBeforeSkill(Player player, long tooEarlyMillis, int lastSkillId) {
		record(player, new AutoAttackBeforeSkill(tooEarlyMillis, lastSkillId));
	}

	public static void recordAutoAttackTooFast(Player player, long intervalMillis, long headStartMillis) {
		record(player, new AutoAttackTooFast(intervalMillis, headStartMillis));
	}

	/**
	 * @param hitTime
	 *          The hit time the damage was scheduled with, or 0 if the attack was dropped
	 */
	public static void recordSummonAttack(Player master, long intervalMillis, int clientHitTime, int hitTime, boolean accepted) {
		record(master, new SummonAttack(intervalMillis, clientHitTime, hitTime, accepted));
	}

	private static void record(Player player, Event event) {
		int flags = 0;
		if (player.getMoveController().isInMove())
			flags |= MotionAuditTrail.MOVING;
		if (player.isInRobotMode())
			flags |= MotionAuditTrail.MECH;
		if (player.isHitTimeBoosted())
			flags |= MotionAuditTrail.HIT_TIME_BOOSTED;
		player.getMotionAuditTrail().add(event, flags, player.getGameStats().getAttackSpeed().getCurrent());
	}

	public static void recordJump(Player player) {
		recordMovement(player, Movement.JUMP);
	}

	public static void recordLanding(Player player) {
		recordMovement(player, Movement.LAND);
	}

	/**
	 * Records a jump or a landing, only for players whose trail exists already, so jumping around in town costs nothing
	 */
	private static void recordMovement(Player player, Movement movement) {
		MotionAuditTrail trail = player.findMotionAuditTrail();
		if (trail != null)
			trail.add(movement, 0, player.getGameStats().getAttackSpeed().getCurrent());
	}

	public static void log(Player player, String message) {
		String entry = message + " [" + describeState(player) + "]";
		AuditLogger.log(player, entry, false);
		if (LoggingConfig.LOG_AUDIT) {
			String trail = player.getMotionAuditTrail().dump(TRAIL_DUMP_INTERVAL_MILLIS);
			if (trail != null)
				log.info("{} {}{}", player, entry, trail);
		}
	}

	private static String describeState(Player player) {
		MotionAuditTrail trail = player.findMotionAuditTrail();
		String recentJump = trail == null ? null : trail.describeRecentJump(RECENT_JUMP_MILLIS);
		return (recentJump == null ? "" : recentJump + ", ") + player.getRace() + " " + player.getGender() + ", weapons " + player.getEquipment().getMainHandWeaponType() + "/"
			+ player.getEquipment().getOffHandWeaponType() + ", attack speed " + player.getGameStats().getAttackSpeed().getCurrent() + " ms (base "
			+ player.getGameStats().getBaseAttackSpeed() + "), casting speed "
			+ Math.round(player.getGameStats().getReverseStat(StatEnum.BOOST_CASTING_TIME, 1000).getCurrent() / 10f) / 100f
			+ (player.isHitTimeBoosted() ? ", hit time boosted" : "") + (player.getMoveController().isInMove() ? ", moving" : "")
			+ (player.isInRobotMode() ? ", mech" : "") + describeRoundTrip(player);
	}

	private static String describeRoundTrip(Player player) {
		AionConnection connection = player.getClientConnection();
		int roundTripMillis = connection == null ? -1 : connection.getRoundTripMillis();
		return roundTripMillis < 0 ? "" : ", round trip " + roundTripMillis + " ms (deviation " + connection.getRoundTripDeviationMillis() + " ms)";
	}
}
