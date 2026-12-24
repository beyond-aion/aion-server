package com.aionemu.gameserver.controllers.attack;

import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.dataholders.MotionData.AttackHitTimes;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Item;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.templates.item.WeaponStats;
import com.aionemu.gameserver.model.templates.item.enums.ItemGroup;
import com.aionemu.gameserver.skillengine.model.SkillTemplate;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.audit.MotionAudit;

/**
 * Checks the auto attacks a player's client announces: how often they come, and when the client says they land. The client is trusted with neither,
 * but no single late or early packet is punished either, so every decision rests on a tolerance or on a count over several auto attacks.
 * <p>
 * The rate is checked with the running head start of {@link AttackRateBalance}.
 */
public class AutoAttackValidator {

	/** A streak this long is worth reporting as a rate that the attack speed does not explain, not as an isolated early packet */
	private static final int SUSPICION_DROP_STREAK = 5;
	/**
	 * The widest corridor around the attack animation for weapons with a projectile, however far the shooter and the target may have moved
	 */
	private static final int MAX_HIT_TIME_TOLERANCE_MILLIS = 200;
	/**
	 * Corridor around the attack animation when the attack speed changed since the last auto attack, which the client may not have seen yet when it
	 * computed the hit time: a 10 % change moves a 1000 ms marker by 100 ms
	 */
	private static final int ATTACK_SPEED_CHANGE_TOLERANCE_MILLIS = 100;
	/** Corridor around the attack animation for rounding, when the client computed with the same attack speed as the server */
	private static final int ROUNDING_TOLERANCE_MILLIS = 20;
	/** How long a shooter may already be moving on its client before the server learns of it, as the client sends the move after the attack */
	private static final int UNREPORTED_MOVE_MILLIS = 200;
	/** The longest stretch of movement since the last movement packet that is taken into account */
	private static final int MAX_MOVE_MILLIS = 1000;
	/** Added to the shooter's round trip for the client's own timing of sending and showing movement */
	private static final int VIEW_DELAY_MARGIN_MILLIS = 100;
	/** How far outside the corridor a hit time has to be before it is worth an audit entry, for weapons with a projectile */
	private static final int HIT_TIME_AUDIT_THRESHOLD_MILLIS = 500;
	/** The same for weapons without a projectile */
	private static final int MELEE_HIT_TIME_AUDIT_THRESHOLD_MILLIS = 200;

	private final AttackRateBalance rateBalance = new AttackRateBalance();
	private long lastIntervalMillis;
	private long shortestIntervalMillis;
	private int totalAutoAttacks;
	private int droppedTotal;
	private int droppedAutoAttacks;
	private boolean attackDelayFlagged;
	/** Whether the attack speed differs from the one at the previous accepted auto attack */
	private boolean attackSpeedChanged = true;

	/**
	 * @return True if the auto attack may go through. One that may not is to be dropped without a response, since SM_ATTACK_RESPONSE.STOP_* makes the
	 *         client stop attacking altogether instead of skipping one auto attack.
	 */
	public boolean isAllowed(Player player, Creature target) {
		long now = System.currentTimeMillis();
		totalAutoAttacks++;
		// a blocked attack stays out of the rate: if it was held up, the next one follows it early, and would be dropped as well for its lateness
		if (isBlockedByLastSkill(player, target, now))
			return false;
		long interval = takeInterval(now);
		int attackSpeed = player.getGameStats().getAttackSpeed().getCurrent();
		boolean speedChanged = attackSpeed != rateBalance.getLastAttackSpeed();
		if (!rateBalance.tryAccept(interval, attackSpeed)) {
			dropTooFast(player, target, interval);
			return false;
		}
		attackSpeedChanged = speedChanged;
		lastIntervalMillis = interval;
		droppedAutoAttacks = 0;
		return true;
	}

	/**
	 * @return Milliseconds since the previous auto attack whose rate was checked, accepted or not, or -1 for the first one of the session
	 */
	private long takeInterval(long now) {
		long interval = rateBalance.takeInterval(now);
		if (interval > 0 && (shortestIntervalMillis == 0 || interval < shortestIntervalMillis))
			shortestIntervalMillis = interval;
		return interval;
	}

	/**
	 * @return True if the last skill's animation still forbids acting. No tolerance here: the client starts that animation only on
	 *         SM_CASTSPELL_RESULT, so an honest auto attack arrives after this anyway.
	 */
	private boolean isBlockedByLastSkill(Player player, Creature target, long now) {
		long blockedMillis = player.getNextAttackUse() - now;
		if (blockedMillis <= 0)
			return false;
		SkillTemplate lastSkill = player.getLastSkill();
		MotionAudit.recordAutoAttackBeforeSkill(player, blockedMillis, lastSkill == null ? 0 : lastSkill.getSkillId());
		droppedTotal++;
		droppedAutoAttacks++;
		MotionAudit.log(player, "auto attacked " + blockedMillis + " ms before the animation of skill " + (lastSkill == null ? "?" : lastSkill.getSkillId())
			+ " allows it (weapon: " + getWeaponName(player) + ", target: " + target.getName() + ", " + describeRate() + ")");
		return true;
	}

	private void dropTooFast(Player player, Creature target, long interval) {
		long headStart = rateBalance.getCheckedHeadStartMillis();
		MotionAudit.recordAutoAttackTooFast(player, interval, headStart);
		droppedTotal++;
		droppedAutoAttacks++;
		MotionAudit.log(player, "auto attacked after " + interval + " ms at " + player.getGameStats().getAttackSpeed().getCurrent() + " ms attack speed, "
			+ headStart + " ms ahead in total (weapon: " + getWeaponName(player) + ", target: " + target.getName() + ", " + describeRate() + ")");
	}

	/**
	 * @return The counters that make a raised attack rate readable in one line: how many packets of how many were dropped, the current streak, and
	 *         the shortest interval seen, which is the number an honest client cannot go below for long
	 */
	private String describeRate() {
		StringBuilder sb = new StringBuilder("dropped ").append(droppedTotal).append(" of ").append(totalAutoAttacks).append(", streak ")
			.append(droppedAutoAttacks);
		if (shortestIntervalMillis > 0)
			sb.append(", shortest interval ").append(shortestIntervalMillis).append(" ms");
		if (droppedAutoAttacks == SUSPICION_DROP_STREAK)
			sb.append(", a rate the attack speed does not explain");
		return sb.toString();
	}

	/**
	 * Limits the hit time to what the attack animation can produce, as it schedules the damage and a modified client can send anything.
	 *
	 * @param reportedAnimation
	 *          The number of the attack animation the client says it played, or 0 if unknown
	 */
	public int validateHitTime(Player player, Creature target, int hitTime, int reportedAnimation) {
		// Stricter than retail: the retail server never compares the auto attack hit time with the animation, it only caps it at 10000 ms
		// (CM_ATTACK does that here too). If the audit shows honest hit times corrected, return the raw value instead.
		int usedHitTime = correctHitTime(player, target, hitTime);
		MotionAudit.recordAutoAttack(player, lastIntervalMillis, rateBalance.getCheckedHeadStartMillis(), hitTime, usedHitTime, reportedAnimation,
			PositionUtil.getDistance(player, target));
		return usedHitTime;
	}

	private int correctHitTime(Player player, Creature target, int hitTime) {
		if (player.isInRobotMode()) { // a mech auto attack carries no hit time, it hits at once and the client plays out its animation on its own
			if (hitTime != 0)
				MotionAudit.log(player, "sent hit time " + hitTime + " for an auto attack in mech mode, where the client sends none (target: "
					+ target.getName() + ")");
			return 0;
		}
		AttackHitTimes hitTimes = DataManager.MOTION_DATA.calculateAutoAttackHitTimes(player);
		if (hitTimes == null)
			return hitTime;
		double distance = PositionUtil.getDistance(player, target);
		Item weapon = player.getEquipment().getMainHandWeapon();
		// the client takes the projectile speed from the weapon it shows, so a weapon skin decides it
		WeaponStats skinStats = weapon == null ? null : weapon.getItemSkinTemplate().getWeaponStats(); // null if the skin is not a weapon
		int ammoSpeed = skinStats == null ? 0 : skinStats.getAmmoSpeed();
		boolean hasFlightTerm = ammoSpeed != 0;
		int flightMillis = hasFlightTerm ? PositionUtil.calculateFlightMillis(player, target, ammoSpeed) : 0;
		int tolerance = attackSpeedChanged ? ATTACK_SPEED_CHANGE_TOLERANCE_MILLIS : ROUNDING_TOLERANCE_MILLIS;
		if (hasFlightTerm)
			tolerance = Math.min(MAX_HIT_TIME_TOLERANCE_MILLIS, tolerance + calculateFlightToleranceMillis(player, target, ammoSpeed));
		int minHitTime = Math.max(0, hitTimes.lowestMillis() + flightMillis - tolerance);
		int maxHitTime = hitTimes.highestMillis() + flightMillis + tolerance;
		if (hitTime >= minHitTime && hitTime <= maxHitTime)
			return hitTime;
		int correctedHitTime = Math.clamp(hitTime, minHitTime, maxHitTime);
		// the value is corrected either way, an audit entry is only worth it once nothing honest explains the distance
		if (Math.abs(hitTime - correctedHitTime) > (hasFlightTerm ? HIT_TIME_AUDIT_THRESHOLD_MILLIS : MELEE_HIT_TIME_AUDIT_THRESHOLD_MILLIS))
			MotionAudit.log(player, "sent hit time " + hitTime + " for an auto attack, expected " + minHitTime + " to " + maxHitTime + " (weapon: "
				+ getWeaponName(player) + ", target: " + target.getName() + " at " + Math.round(distance) + "m, flight: " + flightMillis + " ms)");
		return correctedHitTime;
	}

	/**
	 * @return How much the flight time the client computed may differ from the server's. The client measures the distance when it fires, centre to
	 *         centre like the server, so the difference is only how far both sides may have moved apart from what each of them knew: the shooter
	 *         since its last movement packet, the target since its last one plus the time the shooter's client is behind the server, which shows
	 *         the target where the server had it about one round trip ago. Against a target that stands still, it is next to nothing.
	 */
	private static int calculateFlightToleranceMillis(Player player, Creature target, int ammoSpeed) {
		long now = System.currentTimeMillis();
		long shooterMoveMillis = now - player.getMoveController().getLastMoveUpdate();
		float distance = PositionUtil.calculateMaxCoveredDistance(player,
			Math.min(player.getMoveController().isInMove() ? MAX_MOVE_MILLIS : UNREPORTED_MOVE_MILLIS, shooterMoveMillis));
		long viewDelayMillis = player.getRoundTripToleranceMillis() + VIEW_DELAY_MARGIN_MILLIS;
		long targetMoveMillis = now - target.getMoveController().getLastMoveUpdate();
		if (target.getMoveController().isInMove() || targetMoveMillis < viewDelayMillis) // a target that just stopped still runs on the client
			distance += PositionUtil.calculateMaxCoveredDistance(target, Math.min(MAX_MOVE_MILLIS, targetMoveMillis) + viewDelayMillis);
		return (int) Math.ceil(distance * 1000 / ammoSpeed);
	}

	/**
	 * Logs when the client starts flagging its auto attacks for an attack delay that was changed in its memory, once until the flag goes away again.
	 */
	public void checkAttackDelayFlag(Player player, boolean flagged) {
		// Stricter than retail: the retail server ignores this flag. An honest client never sets it, so if the audit shows it on honest players,
		// stop logging it.
		if (flagged && !attackDelayFlagged)
			MotionAudit.log(player, "auto attacked with an attack delay that was changed in the client's memory (weapon: " + getWeaponName(player) + ")");
		attackDelayFlagged = flagged;
	}

	/**
	 * Forgets everything learned about the client's pace, for a player who just entered the world.
	 */
	public void reset() {
		rateBalance.reset();
		attackSpeedChanged = true;
		lastIntervalMillis = 0;
		shortestIntervalMillis = 0;
		totalAutoAttacks = 0;
		droppedTotal = 0;
		droppedAutoAttacks = 0;
		attackDelayFlagged = false;
	}

	private static String getWeaponName(Player player) {
		ItemGroup weapon = player.getEquipment().getMainHandWeaponType();
		ItemGroup offHand = player.getEquipment().getOffHandWeaponType();
		if (weapon == null)
			return "none";
		return offHand == null ? weapon.name() : weapon.name() + "+" + offHand.name();
	}
}
