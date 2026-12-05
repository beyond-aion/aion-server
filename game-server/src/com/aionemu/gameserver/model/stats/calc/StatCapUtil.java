package com.aionemu.gameserver.model.stats.calc;

import static com.aionemu.gameserver.model.stats.container.StatEnum.*;

import java.util.EnumMap;
import java.util.List;
import java.util.function.Consumer;

import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.stats.container.CombatMode;
import com.aionemu.gameserver.model.stats.container.RatioType;
import com.aionemu.gameserver.model.stats.container.StatEnum;

/**
 * @author ATracer, Neon
 */
public class StatCapUtil {

	private static final EnumMap<StatEnum, StatCapRule> limits = new EnumMap<>(StatEnum.class);

	static {
		registerDefaults();
	}

	private static void registerDefaults() {
		register(MAXHP, (creature, _) -> creature instanceof Player ? 100 : 1, CapFunction.UNLIMITED_UPPER);
		register(MAXMP, (creature, _) -> creature instanceof Player ? 1 : 0, CapFunction.UNLIMITED_UPPER);
		register(ATTACK_SPEED, StatCapUtil::clampAttackSpeed);
		register(HIT_COUNT, 1, 8);
		register(SPEED, StatCapUtil::getMovementSpeedLowerCap, StatCapUtil::getMovementSpeedUpperCap);
		register(FLY_SPEED, StatCapUtil::getMovementSpeedLowerCap, StatCapUtil::getMovementSpeedUpperCap);
		register(HEAL_BOOST, -1000, 1000);
		register(EVASION, 0, CapFunction.UNLIMITED_UPPER, 300);
		register(PARRY, 0, CapFunction.UNLIMITED_UPPER, 400);
		register(BLOCK, 0, CapFunction.UNLIMITED_UPPER, 500);
		register(PHYSICAL_CRITICAL, 0, CapFunction.UNLIMITED_UPPER, 500);
		register(MAGICAL_CRITICAL, 0, CapFunction.UNLIMITED_UPPER, 500);
		register(MAGICAL_RESIST, 0, CapFunction.UNLIMITED_UPPER, 900); // diffLimit in PvP: 500 (see StatFunctions#calculateMagicalResistRate)
		register(BOOST_MAGICAL_SKILL, 0, CapFunction.UNLIMITED_UPPER, 2900);
		for (StatEnum stat : List.of(PHYSICAL_CRITICAL_RESIST, MAGICAL_CRITICAL_RESIST, PHYSICAL_CRITICAL_DAMAGE_REDUCE, MAGICAL_CRITICAL_DAMAGE_REDUCE))
			register(stat, 0, 700);
		for (StatEnum stat : List.of(POWER, AGILITY, ACCURACY, HEALTH, KNOWLEDGE, WILL))
			register(stat, 80, 999);
		for (StatEnum stat : List.of(PHYSICAL_ATTACK, MAGICAL_ATTACK, PHYSICAL_DEFENSE, MAGICAL_DEFEND, PHYSICAL_ACCURACY, MAGICAL_ACCURACY))
			register(stat, 0, CapFunction.UNLIMITED_UPPER);
		for (StatEnum stat : List.of(WATER_RESISTANCE, FIRE_RESISTANCE, EARTH_RESISTANCE, WIND_RESISTANCE, DARK_RESISTANCE, LIGHT_RESISTANCE))
			register(stat, (creature, _) -> -getElementalDefenseCapForCreature(creature), (creature, _) -> getElementalDefenseCapForCreature(creature));
	}

	public static int getElementalDefenseBaseValue() {
		return 1300;
	}

	public static void calculateBaseValue(Stat2 stat, Creature creature) {
		if (stat.isAbsolute()) {
			if (stat.getExactCurrent() < 0 && (stat.getStat() == SPEED || stat.getStat() == FLY_SPEED))
				stat.setCurrent(0);
			return;
		}
		if (stat.getExactCurrent() > stat.getUpperLimit())
			stat.setCurrent(stat.getUpperLimit());
		StatCapRule rule = getRule(stat.getStat());
		rule.adjuster().accept(stat);
		int upperCap = rule.upperCap().apply(creature, stat);
		cap(stat, rule.lowerCap(stat, upperCap), upperCap);
		if (stat.getExactCurrent() < stat.getLowerLimit())
			stat.setCurrent(stat.getLowerLimit());
	}

	public static int getElementalDefenseCapForCreature(Creature creature) {
		if (creature instanceof Player) {
			return 1000 + Math.max(0, creature.getLevel() - 50) * 10;
		}
		return getElementalDefenseBaseValue();
	}

	private static void clampAttackSpeed(Stat2 stat) { // attack delay is capped to [500, 10000] ms and afterwards to [base * 0.5, base * 2]
		int attackDelay = Math.clamp(stat.getCurrent(), 500, 10000);
		attackDelay = Math.clamp(attackDelay, (int) (stat.getBase() * 0.5f), stat.getBase() * 2);
		if (attackDelay != stat.getCurrent())
			stat.setCurrent(attackDelay);
	}

	private static int getMovementSpeedLowerCap(Creature creature, Stat2 stat) {
		if (isMovementSpeedUncapped(creature))
			return 0;
		return Math.max(100, Math.round(stat.getExactCurrentWithoutBonus() / 10));
	}

	private static int getMovementSpeedUpperCap(Creature creature, Stat2 stat) {
		if (isMovementSpeedUncapped(creature))
			return Integer.MAX_VALUE;
		return Math.min(16000, Math.round(stat.getExactCurrentWithoutBonus() * 2));
	}

	private static boolean isMovementSpeedUncapped(Creature creature) {
		return creature instanceof Player player && player.isStaff();
	}

	public static int getDifferenceLimit(StatEnum stat) {
		return getRule(stat).diffLimit();
	}

	public static int clampStatValue(StatEnum stat, Creature creature, int value) {
		Stat2 unmodified = new AdditionStat(stat, value, creature);
		StatCapRule rule = getRule(stat);
		int upperCap = rule.upperCap().apply(creature, unmodified);
		return Math.clamp(value, rule.lowerCap(unmodified, upperCap), upperCap);
	}

	public static int limitValueForPvpOrPveStat(CombatMode mode, RatioType type, int value) {
		// Note: PvP/PvE ratio caps are symmetric:
		// - attack min is fixed, defense max is fixed
		// - upper/lower bounds depend on combat mode
		Cap cap = switch (mode) {
			case PVP -> switch (type) {
				case ATTACK -> new Cap(-900, 1000);
				case DEFENSE -> new Cap(-1000, 900);
			};
			case PVE -> switch (type) {
				case ATTACK -> new Cap(-900, 5000);
				case DEFENSE -> new Cap(-5000, 900);
			};
		};

		return Math.clamp(value, cap.min(), cap.max());
	}

	private static void cap(Stat2 stat2, int lowerCap, int upperCap) {
		float exactCurrent = stat2.getExactCurrent();
		if (exactCurrent > upperCap)
			stat2.setCurrent(upperCap);
		else if (exactCurrent < lowerCap)
			stat2.setCurrent(lowerCap);
	}

	private static void register(StatEnum stat, int lowerCap, int upperCap) {
		register(stat, (_, _) -> lowerCap, (_, _) -> upperCap, Integer.MAX_VALUE, _ -> {});
	}

	private static void register(StatEnum stat, CapFunction lowerCap, CapFunction upperCap) {
		register(stat, lowerCap, upperCap, Integer.MAX_VALUE, _ -> {});
	}

	private static void register(StatEnum stat, int lowerCap, CapFunction upperCap) {
		register(stat, (_, _) -> lowerCap, upperCap, Integer.MAX_VALUE, _ -> {});
	}

	private static void register(StatEnum stat, int lowerCap, CapFunction upperCap, int diffLimit) {
		register(stat, (_, _) -> lowerCap, upperCap, diffLimit, _ -> {});
	}

	private static void register(StatEnum stat, Consumer<Stat2> adjuster) {
		register(stat, CapFunction.UNLIMITED_LOWER, CapFunction.UNLIMITED_UPPER, Integer.MAX_VALUE, adjuster);
	}

	private static void register(StatEnum stat, CapFunction lowerCap, CapFunction upperCap, int diffLimit, Consumer<Stat2> adjuster) {
		if (limits.putIfAbsent(stat, new StatCapRule(lowerCap, upperCap, diffLimit, adjuster)) != null)
			throw new IllegalArgumentException("A limit for " + stat + " is already registered");
	}

	private static StatCapRule getRule(StatEnum stat) {
		return limits.getOrDefault(stat, StatCapRule.UNLIMITED);
	}

	private record Cap(int min, int max) {}

	/**
	 * Upper or lower limit of a stat. Limits which are relative to the stat itself, like movement speed being capped at twice its base, compute it from
	 * the passed {@link Stat2}.
	 */
	@FunctionalInterface
	private interface CapFunction {

		CapFunction UNLIMITED_LOWER = (_, _) -> Integer.MIN_VALUE;
		CapFunction UNLIMITED_UPPER = (_, _) -> Integer.MAX_VALUE;

		int apply(Creature creature, Stat2 stat);
	}

	private record StatCapRule(CapFunction lowerCap, CapFunction upperCap, int diffLimit, Consumer<Stat2> adjuster) {

		private int lowerCap(Stat2 stat, int upper) {
			return Math.min(lowerCap.apply(stat.getOwner(), stat), upper);
		}

		private static final StatCapRule UNLIMITED = new StatCapRule(CapFunction.UNLIMITED_LOWER, CapFunction.UNLIMITED_UPPER, Integer.MAX_VALUE,
			_ -> {});
	}
}
