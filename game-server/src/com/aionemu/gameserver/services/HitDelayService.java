package com.aionemu.gameserver.services;

/**
 * Delays from the start of an attack or skill to the moment its hit is applied on the server. The hit times sent to the client do not change: the server
 * applies the hit a little before the client shows it.
 */
public class HitDelayService {

	/**
	 * The hit of an auto attack is applied this long before its hit time.
	 */
	private static final int AUTO_ATTACK_EARLY_MILLIS = 50;
	/**
	 * The effects of a skill are applied this long before their hit time.
	 */
	private static final int SKILL_EFFECT_EARLY_MILLIS = 50;
	/**
	 * The effects of a skill are never applied sooner than this after the cast starts.
	 */
	private static final int SKILL_EFFECT_MIN_DELAY_MILLIS = 100;
	/**
	 * The effects of a damage skill without hit time are applied this long after the cast ends.
	 */
	private static final int ZERO_HIT_TIME_DAMAGE_SKILL_DELAY_MILLIS = 100;
	/**
	 * The forced move of a knockback is sent this long before the hit time.
	 */
	private static final int EARLY_FORCED_MOVE_MILLIS = 350;
	/**
	 * Knockbacks with a hit time below this are not moved early, their position in the cast result is enough.
	 */
	private static final int EARLY_FORCED_MOVE_MIN_HIT_TIME_MILLIS = 361;

	/**
	 * @param hitTimeMillis the hit time of the auto attack that is sent to the client
	 * @return the delay in milliseconds until the auto attack is applied on the server, 0 if it is applied at once
	 */
	public static int autoAttackHitDelayMillis(int hitTimeMillis) {
		if (hitTimeMillis <= 0)
			return 0;
		return Math.max(hitTimeMillis - AUTO_ATTACK_EARLY_MILLIS, 0);
	}

	/**
	 * @param hitTimeMillis the hit time of the skill that is sent to the client
	 * @return the delay in milliseconds until the effects of the skill are applied on the server, 0 if they are applied at once
	 */
	public static int skillEffectHitDelayMillis(int hitTimeMillis) {
		if (hitTimeMillis <= 0)
			return 0;
		return Math.max(hitTimeMillis - SKILL_EFFECT_EARLY_MILLIS, SKILL_EFFECT_MIN_DELAY_MILLIS);
	}

	/**
	 * @return the delay in milliseconds until the effects of a damage skill without hit time are applied on the server
	 */
	public static int zeroHitTimeDamageSkillDelayMillis() {
		return ZERO_HIT_TIME_DAMAGE_SKILL_DELAY_MILLIS;
	}

	/**
	 * @param hitTimeMillis the hit time of the skill that is sent to the client
	 * @return the delay in milliseconds until the forced move of a knockback is sent, -1 if it is not sent early
	 */
	public static int earlyForcedMoveDelayMillis(int hitTimeMillis) {
		if (hitTimeMillis < EARLY_FORCED_MOVE_MIN_HIT_TIME_MILLIS)
			return -1;
		return hitTimeMillis - EARLY_FORCED_MOVE_MILLIS;
	}

	/**
	 * @param hitTimeMillis     the hit time of the skill that is sent to the client
	 * @param effectDelayMillis the delay until the effects of the skill are applied on the server
	 * @return the delay in milliseconds from the application of the effects until the abnormal states start, 0 if they start with the application
	 */
	public static int stateDelayMillis(int hitTimeMillis, int effectDelayMillis) {
		return Math.max(hitTimeMillis - effectDelayMillis, 0);
	}
}
