package com.aionemu.gameserver.services;

import java.util.Arrays;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.items.ItemSlot;
import com.aionemu.gameserver.model.items.NpcEquippedGear;
import com.aionemu.gameserver.model.templates.item.ItemTemplate;
import com.aionemu.gameserver.model.templates.item.enums.ItemGroup;
import com.aionemu.gameserver.skillengine.model.Motion;
import com.aionemu.gameserver.skillengine.model.MotionTime;
import com.aionemu.gameserver.skillengine.model.NpcTimes;
import com.aionemu.gameserver.skillengine.model.SkillTemplate;
import com.aionemu.gameserver.utils.PositionUtil;

/**
 * Animation based times of NPC attacks and skills.
 */
public class NpcMotionService {

	private static final String AUTO_ATTACK_MOTION = "cattack";
	private static final int DEFAULT_HIT_MILLIS = 300;
	private static final int DEFAULT_SKILL_ANIMATION_MILLIS = 800;

	/**
	 * Wait of an NPC after its skill was cancelled: it replaces the wait of the cancelled skill.
	 */
	public static final int SKILL_CANCEL_WAIT_MILLIS = 100;

	/**
	 * The index of a random auto attack animation of the NPC's model, or -1 if the model has none.
	 */
	public static int chooseAutoAttackAnimation(Npc npc) {
		NpcTimes times = getNpcTimes(npc, AUTO_ATTACK_MOTION);
		int[] hitTimes = times == null ? null : times.getHitTimes();
		return hitTimes == null || hitTimes.length == 0 ? -1 : Rnd.nextInt(hitTimes.length);
	}

	/**
	 * Milliseconds until the auto attack with the given animation index hits the target: the hit time of the animation plus the flight time of the
	 * projectile; attack speed does not scale it.
	 */
	public static int calculateAutoAttackHitTime(Npc npc, Creature target, int animation) {
		NpcTimes times = getNpcTimes(npc, AUTO_ATTACK_MOTION);
		int[] hitTimes = times == null ? null : times.getHitTimes();
		int hitTime = hitTimes == null || animation < 0 || animation >= hitTimes.length ? DEFAULT_HIT_MILLIS : hitTimes[animation];
		int ammoSpeed = npc.getObjectTemplate().getAmmoSpeed();
		return ammoSpeed > 0 ? hitTime + PositionUtil.calculateFlightMillis(npc, target, ammoSpeed) : hitTime;
	}

	/**
	 * Milliseconds after an auto attack of the NPC until its next action: the latest hit time of its attack animations, scaled by its attack speed.
	 * 300 ms if the model has no hit times. The attack speed interval still bounds the next attack, see NpcAttackDecision.
	 */
	public static int calculateAutoAttackRecoveryMillis(Npc npc) {
		NpcTimes times = getNpcTimes(npc, AUTO_ATTACK_MOTION);
		int[] hitTimes = times == null ? null : times.getHitTimes();
		int baseMillis = hitTimes != null && hitTimes.length > 0 ? Arrays.stream(hitTimes).max().getAsInt() : DEFAULT_HIT_MILLIS;
		return Math.round(baseMillis * npc.getGameStats().getAttackSpeedRate());
	}

	/**
	 * Milliseconds from the end of an NPC's cast to the hit of its skill: the hit time of the skill animation scaled by the motion speed of the skill, plus
	 * the pre-effect delay of the motion and the flight time of the projectile. Instant skills hit at once.
	 */
	public static int calculateSkillHitTime(Npc npc, Creature target, SkillTemplate skill) {
		Motion motion = skill.getMotion();
		if (motion != null && motion.isInstantSkill())
			return 0;
		NpcTimes times = getNpcTimes(npc, motion == null ? null : motion.getName());
		int[] hitTimes = times == null ? null : times.getHitTimes();
		boolean animationKnown = motion != null && hitTimes != null && hitTimes.length > 0;
		int animationHitMillis = animationKnown ? hitTimes[0] : DEFAULT_HIT_MILLIS;
		int speedPercent = animationKnown ? motion.getSpeed() : 100;
		int flightMillis = skill.getAmmoSpeed() > 0 && target != null ? PositionUtil.calculateFlightMillis(npc, target, skill.getAmmoSpeed()) : 0;
		return sumSkillHitMillis(animationHitMillis, speedPercent, getDelay(motion), flightMillis);
	}

	/**
	 * Milliseconds from the end of an NPC's cast until its next action: the length of the skill animation scaled by the motion speed of the skill, minus
	 * the pre-effect delay of the motion. Without animation length it is the default of 800 ms.
	 */
	public static int calculateSkillRecoveryMillis(Npc npc, SkillTemplate skill) {
		Motion motion = skill.getMotion();
		NpcTimes times = getNpcTimes(npc, motion == null ? null : motion.getName());
		if (motion == null || times == null || times.getLength() == null)
			return DEFAULT_SKILL_ANIMATION_MILLIS;
		return remainingRecoveryMillis(times.getLength(), motion.getSpeed(), getDelay(motion));
	}

	/**
	 * @return Milliseconds from the end of a cast to the hit of a skill: the animation hit time scaled to the motion speed in percent, plus the pre-effect
	 * delay and the flight time, never below 0
	 */
	static int sumSkillHitMillis(int animationHitMillis, int speedPercent, int preFxDelayMillis, int flightMillis) {
		return Math.max(0, scaleByPercent(animationHitMillis, speedPercent) + preFxDelayMillis + flightMillis);
	}

	/**
	 * @return Milliseconds of the skill animation after the cast that remain once the pre-effect delay has passed, the animation length scaled to the motion
	 * speed in percent, never below 0
	 */
	static int remainingRecoveryMillis(int animationLengthMillis, int speedPercent, int preFxDelayMillis) {
		return Math.max(0, scaleByPercent(animationLengthMillis, speedPercent) - preFxDelayMillis);
	}

	private static int scaleByPercent(int millis, int percent) {
		return Math.round(millis * percent / 100f);
	}

	private static int getDelay(Motion motion) {
		return motion == null ? 0 : motion.getDelay();
	}

	private static NpcTimes getNpcTimes(Npc npc, String motionName) {
		MotionTime motionTime = motionName == null ? null : DataManager.MOTION_DATA.getMotionTime(motionName);
		return motionTime == null ? null : motionTime.getNpcTimes(npc.getObjectTemplate().getMesh(), getWeaponCategory(npc));
	}

	/**
	 * @return The category of the animation names of the weapons the NPC holds: its main hand weapon, or "2weapon" (with a gun "2gun") if its off hand
	 * holds a weapon as well, or "noweapon" if its main hand holds none. Only items that are weapons count. The category is empty if the weapon has no
	 * category.
	 */
	private static String getWeaponCategory(Npc npc) {
		NpcEquippedGear gear = npc.getOverrideEquipment();
		ItemTemplate mainHand = getWeapon(gear, ItemSlot.MAIN_HAND);
		if (mainHand == null)
			return "noweapon";
		boolean gun = mainHand.getItemGroup() == ItemGroup.GUN;
		if (getWeapon(gear, ItemSlot.SUB_HAND) != null)
			return gun ? "2gun" : "2weapon";
		return switch (mainHand.getItemGroup()) {
			case SWORD, TOOLHOES -> "1hand";
			case GREATSWORD, TOOLRODS, TOOLPICKS -> "2hand";
			case DAGGER -> "dagger";
			case MACE, NPC_MACE -> "mace";
			case POLEARM -> "polearm";
			case STAFF -> "staff";
			case KEYBLADE -> "keyblade";
			case HARP -> "harp";
			case ORB -> "orb";
			case SPELLBOOK -> "book";
			case GUN -> "1gun";
			case CANNON -> "cannon";
			case BOW -> "bow";
			default -> "";
		};
	}

	private static ItemTemplate getWeapon(NpcEquippedGear gear, ItemSlot slot) {
		ItemTemplate item = gear == null ? null : gear.getItem(slot);
		return item != null && item.isWeapon() ? item : null;
	}
}
