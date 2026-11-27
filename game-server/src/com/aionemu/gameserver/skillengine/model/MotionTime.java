package com.aionemu.gameserver.skillengine.model;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.xml.bind.Unmarshaller;
import jakarta.xml.bind.annotation.*;

import com.aionemu.gameserver.model.Gender;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.items.ItemSlot;
import com.aionemu.gameserver.model.items.NpcEquippedGear;
import com.aionemu.gameserver.model.templates.item.ItemTemplate;
import com.aionemu.gameserver.model.templates.item.enums.ItemGroup;
import com.aionemu.gameserver.model.templates.npc.NpcTemplate;

@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "motion_time")
public class MotionTime {

	@XmlElement(name = "asmodian_female")
	private List<Times> asmodianFemale;
	@XmlElement(name = "asmodian_male")
	private List<Times> asmodianMale;
	@XmlElement(name = "elyos_female")
	private List<Times> elyosFemale;
	@XmlElement(name = "elyos_male")
	private List<Times> elyosMale;
	@XmlElement(name = "robot")
	private List<Times> robot;
	@XmlElement(name = "npc")
	private List<NpcTimes> npc;

	@XmlAttribute(required = true)
	private String name;

	/**
	 * The weapon tokens of the animation names, and the weapon setups each one animates
	 */
	private enum AnimationWeapon {

		ONE_HAND("1hand", single(ItemGroup.SWORD), single(ItemGroup.TOOLHOES)),
		TWO_HAND("2hand", single(ItemGroup.GREATSWORD), single(ItemGroup.TOOLPICKS), single(ItemGroup.TOOLRODS)),
		KEYBLADE("keyblade", single(ItemGroup.KEYBLADE)),
		POLEARM("polearm", single(ItemGroup.POLEARM)),
		DAGGER("dagger", single(ItemGroup.DAGGER)),
		MACE("mace", single(ItemGroup.MACE)),
		STAFF("staff", single(ItemGroup.STAFF)),
		// the other dual setups need no entry, the WeaponTypeWrapper constructor folds them into these
		DUAL("2weapon", dual(ItemGroup.DAGGER), dual(ItemGroup.SWORD), dual(ItemGroup.MACE)),
		NO_WEAPON("noweapon", single(null)),
		BOOK("book", single(ItemGroup.SPELLBOOK)),
		ORB("orb", single(ItemGroup.ORB)),
		GUN("1gun", single(ItemGroup.GUN)),
		DUAL_GUN("2gun", dual(ItemGroup.GUN)),
		CANNON("cannon", single(ItemGroup.CANNON)),
		BOW("bow", single(ItemGroup.BOW)),
		HARP("harp", single(ItemGroup.HARP));

		private static final Map<String, AnimationWeapon> BY_TOKEN = Arrays.stream(values()).collect(Collectors.toMap(w -> w.token, w -> w));

		private final String token;
		private final List<WeaponTypeWrapper> setups;

		AnimationWeapon(String token, WeaponTypeWrapper... setups) {
			this.token = token;
			this.setups = List.of(setups);
		}

		private static WeaponTypeWrapper single(ItemGroup weapon) {
			return new WeaponTypeWrapper(weapon, null);
		}

		private static WeaponTypeWrapper dual(ItemGroup weapon) {
			return new WeaponTypeWrapper(weapon, weapon);
		}

		static AnimationWeapon ofToken(String token) {
			AnimationWeapon weapon = BY_TOKEN.get(token);
			if (weapon == null)
				throw new IllegalArgumentException(token + " is not implemented");
			return weapon;
		}

		/**
		 * @return The token whose animation a weapon in the main hand plays, null for an item that has none
		 */
		static AnimationWeapon ofMainHand(ItemGroup weapon) {
			for (AnimationWeapon animationWeapon : values())
				if (animationWeapon != NO_WEAPON && animationWeapon.setups.contains(single(weapon)))
					return animationWeapon;
			return null;
		}
	}

	public String getName() {
		return name;
	}

	@XmlTransient
	private HashMap<WeaponTypeWrapper, HashMap<Integer, Times>> asmodianFemaleTimeForWeaponType = new HashMap<>();

	@XmlTransient
	private HashMap<WeaponTypeWrapper, HashMap<Integer, Times>> asmodianMaleTimeForWeaponType = new HashMap<>();

	@XmlTransient
	private HashMap<WeaponTypeWrapper, HashMap<Integer, Times>> elyosFemaleTimeForWeaponType = new HashMap<>();

	@XmlTransient
	private HashMap<WeaponTypeWrapper, HashMap<Integer, Times>> elyosMaleTimeForWeaponType = new HashMap<>();

	@XmlTransient
	HashMap<Integer, Times> robotTimes = new HashMap<>();

	/** Times of weapons without an animation of their own, borrowed from the slowest weapon that has one */
	@XmlTransient
	private final Set<HashMap<Integer, Times>> inheritedTimes = Collections.newSetFromMap(new IdentityHashMap<>());

	/** Hit times per variant on an NPC model, keyed by {@link #npcKey} */
	@XmlTransient
	private final HashMap<String, int[]> npcHitTimes = new HashMap<>();

	@XmlTransient
	private final HashMap<String, Integer> npcAnimationLengths = new HashMap<>();

	/**
	 * @return Milliseconds from the start of this motion to its hit point on the model of the given NPC for the weapon it holds, one entry per
	 *         animation variant, or null if its model has no such animation
	 */
	public int[] getNpcHitTimesMillis(NpcTemplate npc) {
		return npc.getMesh() == null ? null : npcHitTimes.get(npcKey(npc.getMesh(), getNpcAnimationWeapon(npc)));
	}

	/**
	 * @return Length of this motion's animation on the model of the given NPC for the weapon it holds in milliseconds, or null if its model has no
	 *         such animation or the length is not given
	 */
	public Integer getNpcAnimationLengthMillis(NpcTemplate npc) {
		return npc.getMesh() == null ? null : npcAnimationLengths.get(npcKey(npc.getMesh(), getNpcAnimationWeapon(npc)));
	}

	private static String npcKey(String mesh, String weapon) {
		return mesh + '/' + weapon;
	}

	/**
	 * @return The weapon token of the NPC's animation names, picked from the items in the main and the off hand: a weapon in both hands plays the
	 *         dual animations ({@code 2gun} with a gun in the main hand), otherwise the main hand weapon decides, and an empty main hand plays
	 *         {@code noweapon} even when the off hand holds a weapon
	 */
	public static String getNpcAnimationWeapon(NpcTemplate npc) {
		NpcEquippedGear equipment = npc.getEquipment();
		ItemTemplate mainHand = equipment == null ? null : equipment.getItem(ItemSlot.MAIN_HAND);
		ItemTemplate offHand = equipment == null ? null : equipment.getItem(ItemSlot.SUB_HAND);
		AnimationWeapon weapon = mainHand == null || !mainHand.isWeapon() ? null : AnimationWeapon.ofMainHand(mainHand.getItemGroup());
		if (weapon == null)
			return AnimationWeapon.NO_WEAPON.token;
		if (offHand != null && offHand.isWeapon())
			return (weapon == AnimationWeapon.GUN ? AnimationWeapon.DUAL_GUN : AnimationWeapon.DUAL).token;
		return weapon.token;
	}

	/**
	 * @return False if the player's weapon has no animation of its own for this motion, so its times are borrowed from the slowest weapon that has one.
	 *         The client then plays nothing and reports a hit time without any animation time in it.
	 */
	public boolean hasOwnAnimation(Player player) {
		if (player.isInRobotMode())
			return true;
		HashMap<Integer, Times> times = getTimesForWeapons(player);
		return times == null || !inheritedTimes.contains(times);
	}

	private HashMap<Integer, Times> getTimesForWeapons(Player player) {
		WeaponTypeWrapper weapons = new WeaponTypeWrapper(player.getEquipment().getMainHandWeaponType(), player.getEquipment().getOffHandWeaponType());
		return switch (player.getRace()) {
			case ASMODIANS -> (player.getGender() == Gender.FEMALE ? asmodianFemaleTimeForWeaponType : asmodianMaleTimeForWeaponType).get(weapons);
			case ELYOS -> (player.getGender() == Gender.FEMALE ? elyosFemaleTimeForWeaponType : elyosMaleTimeForWeaponType).get(weapons);
			default -> null;
		};
	}

	public Times getTimesFor(Player player, int id) {
		HashMap<Integer, Times> times = player.isInRobotMode() ? robotTimes : getTimesForWeapons(player);
		if (times == null)
			return null;
		for (int i = id; i > 0; i--) { // a variant the animation lacks falls back to the one before it
			Times time = times.get(i);
			if (time != null)
				return time;
		}
		return null;
	}

	void afterUnmarshal(Unmarshaller u, Object parent) {
		parseTimesFrom(asmodianFemale, asmodianFemaleTimeForWeaponType);
		parseTimesFrom(asmodianMale, asmodianMaleTimeForWeaponType);
		parseTimesFrom(elyosFemale, elyosFemaleTimeForWeaponType);
		parseTimesFrom(elyosMale, elyosMaleTimeForWeaponType);
		inheritMissingWeapons(asmodianFemaleTimeForWeaponType);
		inheritMissingWeapons(asmodianMaleTimeForWeaponType);
		inheritMissingWeapons(elyosFemaleTimeForWeaponType);
		inheritMissingWeapons(elyosMaleTimeForWeaponType);
		if (robot != null) {
			for (Times time : robot) {
				robotTimes.put(time.getId(), time);
			}
		}
		if (npc != null) {
			for (NpcTimes times : npc) {
				String key = npcKey(times.getMesh(), times.getWeapon());
				if (times.getHitTimesMillis().isEmpty())
					throw new IllegalArgumentException("Motion " + name + " has no hit time for " + key);
				if (npcHitTimes.put(key, times.getHitTimesMillis().stream().mapToInt(Integer::intValue).toArray()) != null)
					throw new IllegalArgumentException("Motion " + name + " has more than one entry for " + key);
				if (times.getLengthMillis() != null)
					npcAnimationLengths.put(key, times.getLengthMillis());
			}
		}

		asmodianFemale = null;
		asmodianMale = null;
		elyosFemale = null;
		elyosMale = null;
		robot = null;
		npc = null;
	}

	/**
	 * Gives every weapon without an animation of its own the slowest one of the weapons that have it, so that no weapon slips past the animation
	 * checks. Dual wielding is left alone, a motion without it falls back to the default hit time.
	 */
	private void inheritMissingWeapons(HashMap<WeaponTypeWrapper, HashMap<Integer, Times>> map) {
		List<WeaponTypeWrapper> heirs = Arrays.stream(AnimationWeapon.values()).filter(w -> w != AnimationWeapon.DUAL)
			.flatMap(w -> w.setups.stream()).toList();
		HashMap<Integer, Times> slowest = new HashMap<>();
		for (WeaponTypeWrapper weapon : heirs) {
			HashMap<Integer, Times> times = map.get(weapon);
			if (times != null)
				times.forEach((id, t) -> slowest.merge(id, t, (a, b) -> b.getMinTime() > a.getMinTime() ? b : a));
		}
		if (slowest.isEmpty())
			return;
		for (WeaponTypeWrapper weapon : heirs)
			map.computeIfAbsent(weapon, k -> {
				HashMap<Integer, Times> borrowed = new HashMap<>(slowest);
				inheritedTimes.add(borrowed);
				return borrowed;
			});
	}

	private void parseTimesFrom(List<Times> times, HashMap<WeaponTypeWrapper, HashMap<Integer, Times>> map) {
		if (times == null)
			return;
		for (Times t : times)
			for (WeaponTypeWrapper setup : AnimationWeapon.ofToken(t.getWeapon()).setups)
				map.computeIfAbsent(setup, k -> new HashMap<>()).put(t.getId(), t);
	}
}
