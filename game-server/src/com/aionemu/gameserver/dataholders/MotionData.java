package com.aionemu.gameserver.dataholders;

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
import com.aionemu.gameserver.model.items.ItemSlot;
import com.aionemu.gameserver.model.templates.item.ItemTemplate;
import com.aionemu.gameserver.model.templates.item.enums.ItemGroup;
import com.aionemu.gameserver.model.templates.npc.NpcTemplate;
import com.aionemu.gameserver.skillengine.model.*;
import com.aionemu.gameserver.utils.PositionUtil;

/**
 * @author kecimis
 */
@XmlRootElement(name = "motion_times")
@XmlAccessorType(XmlAccessType.FIELD)
public class MotionData {

	/**
	 * Motion of the auto attack (original "cattack").
	 */
	private static final String AUTO_ATTACK_MOTION = "cattack";
	/**
	 * Hit time in milliseconds of an NPC auto attack whose model has no attack animation in the client data
	 */
	private static final int MISSING_NPC_AUTO_ATTACK_MILLIS = 300;

	@XmlElement(name = "motion_time")
	private List<MotionTime> motionTimes;

	@XmlTransient
	private final Map<String, MotionTime> motionTimesMap = new HashMap<>();

	void afterUnmarshal(Unmarshaller u, Object parent) {
		for (MotionTime motion : motionTimes) {
			motionTimesMap.put(motion.getName(), motion);
		}
		motionTimes = null;
	}

	public Collection<MotionTime> getMotionTimes() {
		return motionTimesMap.values();
	}

	public MotionTime getMotionTime(String name) {
		return motionTimesMap.get(name);
	}

	public MotionTime getMotionTime(Skill skill) {
		Motion motion = skill.getSkillTemplate().getMotion();
		if (motion == null || motion.getName() == null) // instant skills like Remove Shock (283) or Feint (912)
			return null; // some skills, like Blind Side (3467) or scroll/food buffs have no motion
		return getMotionTime(motion.getName());
	}

	public float calculateAnimationTimeUntilFirstHit(Player player, Skill skill) {
		MotionTime motionTime = getMotionTime(skill);
		if (motionTime == null)
			return 0f;
		Times times = motionTime.getTimesFor(player, 1);
		if (times == null)
			return 0f;
		int motionSpeed = skill.getSkillTemplate().getMotion().getSpeed() * 10;
		float attackRate = player.getGameStats().getAttackSpeedRate();
		float motionSpeedRate = player.isHitTimeBoosted() ? Math.min(attackRate, calculateCastSpeedRate(player.getHitTimeBoostCastSpeed())) : attackRate;
		return (player.isInRobotMode() ? times.getAnimationLength() : times.getMinTime()) * motionSpeed * motionSpeedRate;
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

	private float calculateCastSpeedRate(float castSpeedForAnimationBoost) {
		castSpeedForAnimationBoost = Math.clamp(castSpeedForAnimationBoost, 0.5f, 1f); // these are limits enforced by the game client
		return castSpeedForAnimationBoost + (1 - castSpeedForAnimationBoost) / 2; // only half of the cast speed can affect animations
	}

	/**
	 * The hit times in milliseconds of the auto attack animations of the NPC's model and weapons, or null if the client data has none.
	 */
	private int[] getNpcAutoAttackHitTimes(Npc npc) {
		MotionTime motionTime = getMotionTime(AUTO_ATTACK_MOTION);
		return motionTime == null ? null : motionTime.getNpcHitTimes(npc.getObjectTemplate().getMesh(), getNpcWeaponCategory(npc.getObjectTemplate()));
	}

	/**
	 * The index of a random auto attack animation of the NPC's model, or -1 if the model has none.
	 */
	public int chooseNpcAutoAttackAnimation(Npc npc) {
		int[] hitTimes = getNpcAutoAttackHitTimes(npc);
		return hitTimes == null || hitTimes.length == 0 ? -1 : Rnd.nextInt(hitTimes.length);
	}

	/**
	 * Milliseconds until the auto attack with the given animation index hits the target: the hit time of the animation plus the flight time of the
	 * projectile; attack speed does not scale it.
	 */
	public int calculateNpcAutoAttackHitTime(Npc npc, Creature target, int animation) {
		int[] hitTimes = getNpcAutoAttackHitTimes(npc);
		int hitTime = hitTimes == null || animation < 0 || animation >= hitTimes.length ? MISSING_NPC_AUTO_ATTACK_MILLIS : hitTimes[animation];
		int ammoSpeed = npc.getObjectTemplate().getAmmoSpeed();
		return ammoSpeed > 0 ? hitTime + PositionUtil.calculateFlightMillis(npc, target, ammoSpeed) : hitTime;
	}

	/**
	 * @return The category of the animation names of the weapons the NPC holds: its main hand weapon, or "2weapon" (with a gun "2gun") if its off hand holds
	 * a weapon as well, or "noweapon" if its main hand holds none. Only items that are weapons count. The category is empty if the weapon has no category.
	 */
	private static String getNpcWeaponCategory(NpcTemplate npc) {
		ItemTemplate mainHand = getNpcWeapon(npc, ItemSlot.MAIN_HAND);
		if (mainHand == null)
			return "noweapon";
		boolean gun = mainHand.getItemGroup() == ItemGroup.GUN;
		if (getNpcWeapon(npc, ItemSlot.SUB_HAND) != null)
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

	private static ItemTemplate getNpcWeapon(NpcTemplate npc, ItemSlot slot) {
		ItemTemplate item = npc.getEquipment() == null ? null : npc.getEquipment().getItem(slot);
		if (item == null && npc.getEquipment() != null) {
			npc.getEquipment().init(); // the equipment loads on first access
			item = npc.getEquipment().getItem(slot);
		}
		return item != null && item.isWeapon() ? item : null;
	}

	public int size() {
		return motionTimesMap.size();
	}

	public record AnimationTimes(int lastHitMillis, int fullDurationMillis) {}
}
