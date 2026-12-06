package com.aionemu.gameserver.services;

import java.util.Arrays;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.items.ItemSlot;
import com.aionemu.gameserver.model.templates.item.ItemTemplate;
import com.aionemu.gameserver.model.templates.item.enums.ItemGroup;
import com.aionemu.gameserver.model.templates.npc.NpcTemplate;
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
	 * Wait of an NPC after its skill was cancelled, like the original: it replaces the wait of the cancelled skill.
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
	 * Milliseconds after an auto attack of the NPC until its next action: the length of its attack animations, scaled by its attack speed. If the
	 * animations have no length, the latest hit time is used instead, and 300 ms if there is nothing at all.
	 */
	public static int calculateAutoAttackRecoveryMillis(Npc npc) {
		NpcTimes times = getNpcTimes(npc, AUTO_ATTACK_MOTION);
		int[] hitTimes = times == null ? null : times.getHitTimes();
		int baseMillis;
		if (times != null && times.getLength() != null)
			baseMillis = times.getLength();
		else if (hitTimes != null && hitTimes.length > 0)
			baseMillis = Arrays.stream(hitTimes).max().getAsInt();
		else
			baseMillis = DEFAULT_HIT_MILLIS;
		return Math.round(baseMillis * npc.getGameStats().getAttackSpeedRate());
	}

	/**
	 * Milliseconds from the end of an NPC's cast to the hit of its skill: the hit time of the skill animation plus the flight time of the projectile.
	 */
	public static int calculateSkillHitTime(Npc npc, Creature target, SkillTemplate skill) {
		Motion motion = skill.getMotion();
		if (motion != null && motion.isInstantSkill())
			return 0;
		NpcTimes times = getNpcTimes(npc, motion == null ? null : motion.getName());
		int[] hitTimes = times == null ? null : times.getHitTimes();
		int hitTime = hitTimes == null || hitTimes.length == 0 ? DEFAULT_HIT_MILLIS : hitTimes[0];
		if (skill.getAmmoSpeed() > 0 && target != null)
			hitTime += PositionUtil.calculateFlightMillis(npc, target, skill.getAmmoSpeed());
		return hitTime;
	}

	/**
	 * Milliseconds from the end of an NPC's cast until its next action: the length of the skill animation; attack speed does not scale it.
	 */
	public static int calculateSkillRecoveryMillis(Npc npc, SkillTemplate skill) {
		Motion motion = skill.getMotion();
		NpcTimes times = getNpcTimes(npc, motion == null ? null : motion.getName());
		return times == null || times.getLength() == null ? DEFAULT_SKILL_ANIMATION_MILLIS : times.getLength();
	}

	private static NpcTimes getNpcTimes(Npc npc, String motionName) {
		MotionTime motionTime = motionName == null ? null : DataManager.MOTION_DATA.getMotionTime(motionName);
		return motionTime == null ? null : motionTime.getNpcTimes(npc.getObjectTemplate().getMesh(), getWeaponCategory(npc.getObjectTemplate()));
	}

	/**
	 * @return The category of the animation names of the weapons the NPC holds: its main hand weapon, or "2weapon" (with a gun "2gun") if its off hand
	 * holds a weapon as well, or "noweapon" if its main hand holds none. Only items that are weapons count. The category is empty if the weapon has no
	 * category.
	 */
	private static String getWeaponCategory(NpcTemplate npc) {
		ItemTemplate mainHand = getWeapon(npc, ItemSlot.MAIN_HAND);
		if (mainHand == null)
			return "noweapon";
		boolean gun = mainHand.getItemGroup() == ItemGroup.GUN;
		if (getWeapon(npc, ItemSlot.SUB_HAND) != null)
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

	private static ItemTemplate getWeapon(NpcTemplate npc, ItemSlot slot) {
		ItemTemplate item = npc.getEquipment() == null ? null : npc.getEquipment().getItem(slot);
		if (item == null && npc.getEquipment() != null) {
			npc.getEquipment().init(); // the equipment loads on first access
			item = npc.getEquipment().getItem(slot);
		}
		return item != null && item.isWeapon() ? item : null;
	}
}
