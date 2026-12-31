package com.aionemu.gameserver.dataholders;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.xml.bind.Unmarshaller;
import jakarta.xml.bind.annotation.*;

import com.aionemu.commons.utils.Rnd;

import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.templates.npc.NpcTemplate;
import com.aionemu.gameserver.skillengine.model.*;
import com.aionemu.gameserver.utils.PositionUtil;

/**
 * @author kecimis
 */
@XmlRootElement(name = "motion_times")
@XmlAccessorType(XmlAccessType.FIELD)
public class MotionData {

	private static final String AUTO_ATTACK_MOTION = "cattack";
	/** Hit time of a skill whose motion has no animation for the player */
	private static final int MISSING_MOTION_MILLIS = 300;
	/** Animation length of an NPC skill whose motion has no animation for the NPC */
	private static final int MISSING_NPC_ANIMATION_MILLIS = 800;
	/** Recovery after an NPC skill whose animation ends before its motion delay does */
	private static final int NPC_RECOVERY_WITHOUT_ANIMATION_MILLIS = 2000;

	@XmlElement(name = "motion_time")
	private List<MotionTime> motionTimes;

	@XmlTransient
	private final Map<String, MotionTime> motionTimesMap = new HashMap<>();

	void afterUnmarshal(Unmarshaller u, Object parent) {
		for (MotionTime motion : motionTimes) {
			motionTimesMap.put(motion.getName().toLowerCase(), motion);
		}
		motionTimes = null;
	}

	public Collection<MotionTime> getMotionTimes() {
		return motionTimesMap.values();
	}

	public MotionTime getMotionTime(String name) {
		return motionTimesMap.get(name.toLowerCase());
	}

	public MotionTime getMotionTime(Skill skill) {
		Motion motion = skill.getSkillTemplate().getMotion();
		if (motion == null || motion.getName() == null) // instant skills like Remove Shock (283) or Feint (912)
			return null; // some skills, like Blind Side (3467) or scroll/food buffs have no motion
		return getMotionTime(motion.getName());
	}

	public float calculateAnimationTimeUntilFirstHit(Player player, Skill skill, boolean hitTimeBoosted) {
		MotionTime motionTime = getMotionTime(skill);
		if (motionTime == null)
			return 0f;
		int motionSpeed = skill.getSkillTemplate().getMotion().getSpeed() * 10;
		float attackRate = player.getGameStats().getAttackSpeedRate();
		float motionSpeedRate = hitTimeBoosted ? Math.min(attackRate, calculateCastSpeedRate(player.getHitTimeBoostCastSpeed())) : attackRate;
		if (!motionTime.hasOwnAnimation(player)) // the client plays no animation for this weapon and reports none, but empty hands still wait the default
			return isUnarmed(player) ? MISSING_MOTION_MILLIS / 1000f * motionSpeed * motionSpeedRate : 0f;
		// always the first variant, since the client reports its hit point even when a later charge stage plays another animation
		Times times = motionTime.getTimesFor(player, 1);
		if (times == null)
			return 0f;
		// in a mech the client reports the whole animation instead of its hit point, even though the animation carries one
		return (player.isInRobotMode() ? times.getAnimationLength() : times.getMinTime()) * motionSpeed * motionSpeedRate;
	}

	/**
	 * @return True if the player casts the skill with empty hands, which have no animation of their own for its motion. The hit time the client
	 *         reports is then raised to the default without an audit entry, since an honest client reports zero.
	 */
	public boolean isUnarmedWithoutAnimation(Player player, Skill skill) {
		MotionTime motionTime = getMotionTime(skill);
		return motionTime != null && isUnarmed(player) && !motionTime.hasOwnAnimation(player);
	}

	private static boolean isUnarmed(Player player) {
		return !player.isInRobotMode() && player.getEquipment().getMainHandWeaponType() == null && player.getEquipment().getOffHandWeaponType() == null;
	}

	/**
	 * @return The earliest hit time, before the flight of a projectile, that a client may report for a skill of an NPC it controls (summons,
	 *         mercenaries)
	 */
	public int calculateClientControlledNpcMinHitTime(Creature npc, NpcTemplate template, Skill skill) {
		int[] hitTimes = getNpcHitTimes(getMotionTime(skill), template);
		if (hitTimes == null)
			return getMotionDelay(skill);
		return getMotionDelay(skill)
			+ Math.round(hitTimes[0] * calculateClientControlledNpcAnimationRate(npc, skill));
	}

	/**
	 * @return The latest hit time, before the flight of a projectile, that a client may report for a skill of an NPC it controls (summons,
	 *         mercenaries)
	 */
	public int calculateClientControlledNpcMaxHitTime(Creature npc, NpcTemplate template, Skill skill) {
		MotionTime motionTime = getMotionTime(skill);
		int[] hitTimes = getNpcHitTimes(motionTime, template);
		int animationMillis = Math.max(hitTimes == null ? 0 : hitTimes[0], getNpcAnimationLength(motionTime, template));
		return getMotionDelay(skill) + Math.round(animationMillis * calculateClientControlledNpcAnimationRate(npc, skill));
	}

	/**
	 * @return The factor by which the client stretches the skill animation of an NPC it controls. The motion delay is not part of the animation.
	 */
	private static float calculateClientControlledNpcAnimationRate(Creature npc, Skill skill) {
		Motion motion = skill.getSkillTemplate().getMotion();
		return (motion == null ? 100 : motion.getSpeed()) / 100f * npc.getGameStats().getAttackSpeedRate();
	}

	/**
	 * @return The latest point of the animation at which the client can still report a hit, or zero if the skill has no animation. Hit points beyond
	 *         the animation length exist, so the later of both bounds the corridor.
	 */
	public float calculateMaxAnimationTime(Player player, Skill skill) {
		MotionTime motionTime = getMotionTime(skill);
		if (motionTime == null)
			return 0f;
		if (!motionTime.hasOwnAnimation(player))
			return 0f;
		float longest = 0f;
		for (int motionId = 1; motionId <= 4; motionId++) { // the client can play any variant of the motion
			Times times = motionTime.getTimesFor(player, motionId);
			if (times != null)
				longest = Math.max(longest, Math.max(times.getMaxTime(), times.getAnimationLength()));
		}
		if (longest == 0f)
			return 0f;
		int motionSpeed = skill.getSkillTemplate().getMotion().getSpeed() * 10;
		return longest * motionSpeed * player.getGameStats().getAttackSpeedRate(); // cast speed only ever shortens animations, so it stays out of the upper bound
	}

	public AnimationTimes calculateAnimationTimesAfterLastHit(Player player, Skill skill) {
		MotionTime motionTime = getMotionTime(skill);
		if (motionTime == null)
			return null;
		int motionId = skill instanceof ChargeSkill chargeSkill ? chargeSkill.getMotionId() : Math.max(1, skill.getMultiCastCount());
		Times times = motionTime.getTimesFor(player, motionId);
		if (times == null)
			return null;
		int motionSpeed = skill.getSkillTemplate().getMotion().getSpeed() * 10;
		float attackRate = player.getGameStats().getAttackSpeedRate();
		float motionSpeedRate = skill.allowAnimationBoostByCastSpeed() ? Math.min(attackRate, calculateCastSpeedRate(skill.getCastSpeedForAnimationBoostAndChargeSkills())) : attackRate;
		int animationLastHitMillis = (int) (times.getMaxTime() * motionSpeed * motionSpeedRate);
		int animationFullDurationMillis = (int) (times.getAnimationLength() * motionSpeed * motionSpeedRate);
		return new AnimationTimes(animationLastHitMillis, animationFullDurationMillis);
	}

	/**
	 * @return Milliseconds from the end of an NPC's cast to the hit of its skill, before the flight of a projectile. Neither attack nor motion speed
	 *         scale it.
	 */
	public int calculateNpcHitTime(Npc npc, Skill skill) {
		int[] hitTimes = getNpcHitTimes(getMotionTime(skill), npc.getObjectTemplate());
		return getMotionDelay(skill) + (hitTimes == null ? MISSING_MOTION_MILLIS : hitTimes[0]);
	}

	/**
	 * @return The index of a random attack animation of the NPC's model, or -1 if the model has none
	 */
	public int chooseNpcAutoAttackAnimation(Npc npc) {
		int[] hitTimes = getNpcAutoAttackHitTimes(npc);
		return hitTimes == null ? -1 : Rnd.nextInt(hitTimes.length);
	}

	/**
	 * @param animation
	 *          The index of the attack animation from {@link #chooseNpcAutoAttackAnimation(Npc)}
	 * @return Milliseconds until an auto attack of the NPC hits the target, including the flight of its projectile. Attack speed does not scale it.
	 */
	public int calculateNpcAutoAttackHitTime(Npc npc, Creature target, int animation) {
		int[] hitTimes = getNpcAutoAttackHitTimes(npc);
		int hitTime = hitTimes == null || animation < 0 || animation >= hitTimes.length ? MISSING_MOTION_MILLIS : hitTimes[animation];
		int ammoSpeed = npc.getObjectTemplate().getAmmoSpeed();
		return ammoSpeed > 0 ? hitTime + PositionUtil.calculateFlightMillis(npc, target, ammoSpeed) : hitTime;
	}

	/**
	 * @return Milliseconds from the end of an NPC's cast until its skill animation lets it act again. The next action also waits for the attack
	 *         delay.
	 */
	public int calculateNpcSkillRecoveryMillis(Npc npc, Skill skill) {
		int recovery = getNpcAnimationLength(getMotionTime(skill), npc.getObjectTemplate()) - getMotionDelay(skill);
		return recovery > 0 ? recovery : NPC_RECOVERY_WITHOUT_ANIMATION_MILLIS;
	}

	/**
	 * @return Milliseconds after an auto attack of the NPC until its attack animation lets it act again. The next action also waits for the attack
	 *         delay.
	 */
	public int calculateNpcAutoAttackRecoveryMillis(Npc npc) {
		int[] hitTimes = getNpcAutoAttackHitTimes(npc);
		int latestHit = hitTimes == null ? MISSING_MOTION_MILLIS : Arrays.stream(hitTimes).max().getAsInt();
		return Math.round(latestHit * npc.getGameStats().getAttackSpeedRate());
	}

	/**
	 * @return How long a cast whose skill has no hit animation for the player holds the next skill and auto attack
	 */
	public int calculateMissingMotionMillis(Player player, Skill skill) {
		Motion motion = skill.getSkillTemplate().getMotion();
		int motionSpeed = motion == null ? 100 : motion.getSpeed();
		float attackRate = player.getGameStats().getAttackSpeedRate();
		float motionSpeedRate = skill.allowAnimationBoostByCastSpeed() ? Math.min(attackRate, calculateCastSpeedRate(skill.getCastSpeedForAnimationBoostAndChargeSkills())) : attackRate;
		return Math.round(MISSING_MOTION_MILLIS * motionSpeed / 100f * motionSpeedRate);
	}

	/**
	 * @return The range of hit times the client can report for an auto attack, or null if there is no attack animation for the player's weapon (in
	 *         robot mode there is none, and the client sends zero)
	 */
	public AttackHitTimes calculateAutoAttackHitTimes(Player player) {
		MotionTime motionTime = getMotionTime(AUTO_ATTACK_MOTION);
		if (motionTime == null)
			return null;
		Times firstVariant = motionTime.getTimesFor(player, 1);
		if (firstVariant == null)
			return null;
		Times secondVariant = motionTime.getTimesFor(player, 2); // the client picks either variant, so both are legal
		float attackRate = player.getGameStats().getAttackSpeedRate();
		int first = Math.round(firstVariant.getMinTime() * 1000 * attackRate);
		int second = secondVariant == null ? first : Math.round(secondVariant.getMinTime() * 1000 * attackRate);
		return new AttackHitTimes(Math.min(first, second), Math.max(first, second));
	}

	private int[] getNpcAutoAttackHitTimes(Npc npc) {
		return getNpcHitTimes(getMotionTime(AUTO_ATTACK_MOTION), npc.getObjectTemplate());
	}

	private static int[] getNpcHitTimes(MotionTime motionTime, NpcTemplate npc) {
		return motionTime == null ? null : motionTime.getNpcHitTimesMillis(npc);
	}

	/**
	 * @return The animation length of the motion on the NPC's model, or {@link #MISSING_NPC_ANIMATION_MILLIS} if it has none
	 */
	private static int getNpcAnimationLength(MotionTime motionTime, NpcTemplate npc) {
		Integer length = motionTime == null ? null : motionTime.getNpcAnimationLengthMillis(npc);
		return length == null ? MISSING_NPC_ANIMATION_MILLIS : length;
	}

	private static int getMotionDelay(Skill skill) {
		Motion motion = skill.getSkillTemplate().getMotion();
		return motion == null ? 0 : motion.getDelay();
	}

	private float calculateCastSpeedRate(float castSpeedForAnimationBoost) {
		float rate = castSpeedForAnimationBoost + (1 - castSpeedForAnimationBoost) / 2; // only half of the cast speed can affect animations
		return Math.clamp(rate, 0.75f, 1.5f); // these are limits enforced by the game client, and they cap the result, not the input
	}

	public int size() {
		return motionTimesMap.size();
	}

	public record AnimationTimes(int lastHitMillis, int fullDurationMillis) {}

	public record AttackHitTimes(int lowestMillis, int highestMillis) {}
}
