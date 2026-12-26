package com.aionemu.gameserver.model.stats.calc.functions;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.gameobjects.Item;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.items.RandomBonusEffect;
import com.aionemu.gameserver.model.stats.calc.Stat2;
import com.aionemu.gameserver.model.stats.container.StatEnum;
import com.aionemu.gameserver.model.templates.item.ItemTemplate;
import com.aionemu.gameserver.model.templates.world.WorldMapTemplate;
import com.aionemu.gameserver.utils.stats.CalculationType;

/**
 * @author ATracer
 */
public class PlayerStatFunctions {

	private static final List<IStatFunction> FUNCTIONS = new ArrayList<>();

	static {
		FUNCTIONS.add(new PhysicalAttackFunction());
		FUNCTIONS.add(new MagicalAttackFunction());
		FUNCTIONS.add(new AttackSpeedFunction());
		FUNCTIONS.add(new BoostCastingTimeFunction());
		FUNCTIONS.add(new CombinedWeaponPvpRatioFunction(StatEnum.PVP_ATTACK_RATIO, null));
		FUNCTIONS.add(new CombinedWeaponPvpRatioFunction(StatEnum.PVP_ATTACK_RATIO_PHYSICAL, StatEnum.PVP_ATTACK_RATIO));
		FUNCTIONS.add(new CombinedWeaponPvpRatioFunction(StatEnum.PVP_ATTACK_RATIO_MAGICAL, StatEnum.PVP_ATTACK_RATIO));
		FUNCTIONS.add(new CombinedWeaponPvpRatioFunction(StatEnum.PVP_DEFEND_RATIO, null));
		FUNCTIONS.add(new CombinedWeaponPvpRatioFunction(StatEnum.PVP_DEFEND_RATIO_PHYSICAL, StatEnum.PVP_DEFEND_RATIO));
		FUNCTIONS.add(new CombinedWeaponPvpRatioFunction(StatEnum.PVP_DEFEND_RATIO_MAGICAL, StatEnum.PVP_DEFEND_RATIO));
		FUNCTIONS.add(new PDefFunction());
		FUNCTIONS.add(new MaxHpFunction());
		FUNCTIONS.add(new MaxMpFunction());
		FUNCTIONS.add(new BlockFunction());
		FUNCTIONS.add(new ParryFunction());
		FUNCTIONS.add(new EvasionFunction());
		FUNCTIONS.add(new PhysicalCriticalFunction());
		FUNCTIONS.add(new PhysicalAccuracyFunction());
		FUNCTIONS.add(new PvEAttackRatioFunction());
		FUNCTIONS.add(new PvEDefendRatioFunction());
	}

	public static final List<IStatFunction> getFunctions() {
		return FUNCTIONS;
	}

	public static final void addPredefinedStatFunctions(Player player) {
		player.getGameStats().addEffectOnly(null, FUNCTIONS);
	}
}

class PhysicalAttackFunction extends StatFunction {

	PhysicalAttackFunction() {
		stat = StatEnum.PHYSICAL_ATTACK;
	}

	@Override
	public void apply(Stat2 stat, Set<CalculationType> calculationTypes) {
		if (stat.getOwner() instanceof Player player) {
			int power = stat.getOwner().getGameStats().getPower().getCurrent();
			if (player.getEquipment().getMainHandWeapon() == null) {
				stat.setBaseRate(1 + ((power - 100) * player.getPlayerClass().getNoWeaponPowerMultiplier())/10000f);
			} else {
				if (calculationTypes.contains(CalculationType.SKILL) && calculationTypes.contains(CalculationType.DUAL_WIELD)) {
					if (power > 100)
						power = Rnd.get(100, power);
					else
						power = Rnd.get(power, 100);
				}
				stat.setBaseRate(power * 0.01f);
			}
		}
	}

	@Override
	public int getPriority() {
		return 30;
	}
}

class MaxHpFunction extends StatFunction {

	MaxHpFunction() {
		stat = StatEnum.MAXHP;
	}

	@Override
	public void apply(Stat2 stat, Set<CalculationType> calculationTypes) {
		if (stat.getOwner() instanceof Player player)
			stat.addToBase(player.getGameStats().getHealthDependentAdditionalHp());
	}

	@Override
	public int getPriority() {
		return 30;
	}
}

class MaxMpFunction extends StatFunction {

	MaxMpFunction() {
		stat = StatEnum.MAXMP;
	}

	@Override
	public void apply(Stat2 stat, Set<CalculationType> calculationTypes) {
		if (stat.getOwner() instanceof Player player)
			stat.addToBase(player.getGameStats().getWillDependentAdditionalMp());
	}

	@Override
	public int getPriority() {
		return 30;
	}
}

class MagicalAttackFunction extends StatFunction {

	MagicalAttackFunction() {
		stat = StatEnum.MAGICAL_ATTACK;
	}

	@Override
	public void apply(Stat2 stat, Set<CalculationType> calculationTypes) {
		float knowledge = stat.getOwner().getGameStats().getKnowledge().getCurrent();
		stat.setBaseRate(knowledge * 0.01f);
	}

	@Override
	public int getPriority() {
		return 30;
	}
}

class PDefFunction extends StatFunction {

	PDefFunction() {
		stat = StatEnum.PHYSICAL_DEFENSE;
	}

	@Override
	public void apply(Stat2 stat, Set<CalculationType> calculationTypes) {
		if (stat.getOwner().isInFlyingState())
			stat.setFinalRate(0.6f);
	}
}

class BlockFunction extends StatFunction {
	BlockFunction() {
		stat = StatEnum.BLOCK;
	}

	@Override
	public void apply(Stat2 stat, Set<CalculationType> calculationTypes) {
		if (stat.getOwner() instanceof Player player)
			stat.addToBase(player.getGameStats().getAgilityDependentAdditionalBaseBlock());
	}
}

class ParryFunction extends StatFunction {
	ParryFunction() {
		stat = StatEnum.PARRY;
	}

	@Override
	public void apply(Stat2 stat, Set<CalculationType> calculationTypes) {
		if (stat.getOwner() instanceof Player player)
			stat.addToBase(player.getGameStats().getAgilityDependentAdditionalBaseParry());
	}
}

class EvasionFunction extends StatFunction {
	EvasionFunction() {
		stat = StatEnum.EVASION;
	}

	@Override
	public void apply(Stat2 stat, Set<CalculationType> calculationTypes) {
		if (stat.getOwner() instanceof Player player)
			stat.addToBase(player.getGameStats().getAgilityDependentAdditionalBaseEvasion());
	}
}

class PhysicalCriticalFunction extends StatFunction {
	PhysicalCriticalFunction() {
		stat = StatEnum.PHYSICAL_CRITICAL;
	}

	@Override
	public void apply(Stat2 stat, Set<CalculationType> calculationTypes) {
		if (stat.getOwner() instanceof Player player)
			stat.addToBase(player.getGameStats().getAccuracyDependentAdditionalBasePhysicalCritical());
	}
}

class PhysicalAccuracyFunction extends StatFunction {

	PhysicalAccuracyFunction() {
		stat = StatEnum.PHYSICAL_ACCURACY;
	}

	@Override
	public void apply(Stat2 stat, Set<CalculationType> calculationTypes) {
		if (stat.getOwner() instanceof Player player)
			stat.addToBase(player.getGameStats().getAccuracyDependentAdditionalBasePhysicalAccuracy());
	}
}

class AttackSpeedFunction extends DuplicateStatFunction {

	AttackSpeedFunction() {
		stat = StatEnum.ATTACK_SPEED;
	}

}

class BoostCastingTimeFunction extends DuplicateStatFunction {

	BoostCastingTimeFunction() {
		stat = StatEnum.BOOST_CASTING_TIME;
	}
}

class PvEAttackRatioFunction extends StatFunction {

	PvEAttackRatioFunction() {
		stat = StatEnum.PVE_ATTACK_RATIO;
	}

	@Override
	public void apply(Stat2 stat, Set<CalculationType> calculationTypes) {
		WorldMapTemplate template = DataManager.WORLD_MAPS_DATA.getTemplate(stat.getOwner().getWorldId());
		stat.addToBonus(template.getPvEAttackRatio());
	}
}

class PvEDefendRatioFunction extends StatFunction {

	PvEDefendRatioFunction() {
		stat = StatEnum.PVE_DEFEND_RATIO;
	}

	@Override
	public void apply(Stat2 stat, Set<CalculationType> calculationTypes) {
		WorldMapTemplate template = DataManager.WORLD_MAPS_DATA.getTemplate(stat.getOwner().getWorldId());
		stat.addToBonus(template.getPvEDefendRatio());
	}
}

/**
 * Of a combined two-handed weapon, only the part with the better PvP ratio counts. Bonuses of both parts are applied like those of any other item,
 * so this function takes out what is too much. Charge, enchantment and tempering bonuses are not compared and always count.
 * <p>
 * Different from retail: an idian always counts too. Retail compares it as a bonus of the main part, so it is lost if the fused part is better.
 */
class CombinedWeaponPvpRatioFunction extends StatFunction {

	/** The ratio for both attack types, which is added to this physical or magical one. Null if this is the general ratio itself. */
	private final StatEnum generalRatio;

	CombinedWeaponPvpRatioFunction(StatEnum stat, StatEnum generalRatio) {
		this.stat = stat;
		this.generalRatio = generalRatio;
	}

	@Override
	public void apply(Stat2 stat, Set<CalculationType> calculationTypes) {
		if (!(stat.getOwner() instanceof Player player))
			return;
		Item weapon = player.getEquipment().getMainHandWeapon();
		if (weapon == null || !weapon.hasFusionedItem())
			return;
		int main = sumMainPart(weapon, getName()), fused = sumFusedPart(weapon, getName());
		int generalMain = generalRatio == null ? 0 : sumMainPart(weapon, generalRatio);
		int generalFused = generalRatio == null ? 0 : sumFusedPart(weapon, generalRatio);
		stat.addToBonus(calculateCorrection(main, fused, generalMain, generalFused));
	}

	/**
	 * @return What to add to main + fused, so that together with the better general ratio it makes up the total of the better part.
	 */
	static int calculateCorrection(int main, int fused, int generalMain, int generalFused) {
		return Math.max(generalMain + main, generalFused + fused) - Math.max(generalMain, generalFused) - main - fused;
	}

	private static int sumMainPart(Item weapon, StatEnum ratio) {
		return sum(weapon.getItemTemplate().getModifiers(), ratio, false) + sum(weapon.getBonusStatsEffect(), ratio);
	}

	private static int sumFusedPart(Item weapon, StatEnum ratio) {
		return sum(weapon.getFusionedItemTemplate().getModifiers(), ratio, true) + sum(weapon.getFusionedItemBonusStatsEffect(), ratio);
	}

	private static int sum(RandomBonusEffect bonusEffect, StatEnum ratio) {
		return bonusEffect == null ? 0 : sum(bonusEffect.getStats(), ratio, false);
	}

	private static int sum(List<StatFunction> functions, StatEnum ratio, boolean skipHidden) {
		if (functions == null)
			return 0;
		return functions.stream().filter(f -> f.getName() == ratio && !f.hasConditions() && !(skipHidden && f.isHidden()))
			.mapToInt(StatFunction::getValue).sum();
	}

	@Override
	public int getPriority() {
		return 60;
	}
}

class DuplicateStatFunction extends StatFunction {

	@Override
	public void apply(Stat2 stat, Set<CalculationType> calculationTypes) {
		Item mainWeapon = ((Player) stat.getOwner()).getEquipment().getMainHandWeapon();
		Item offWeapon = ((Player) stat.getOwner()).getEquipment().getOffHandWeapon();
		if (mainWeapon == offWeapon)
			offWeapon = null;

		if (mainWeapon != null) {
			StatFunction func1 = null;
			StatFunction func2 = null;
			List<StatFunction> functions = new ArrayList<>();
			List<StatFunction> functions1 = mainWeapon.getItemTemplate().getModifiers();

			if (functions1 != null) {
				List<StatFunction> f1 = getFunctions(functions1, stat, mainWeapon);
				if (!f1.isEmpty()) {
					func1 = f1.get(0);
					functions.addAll(f1);
				}
			}

			if (mainWeapon.hasFusionedItem()) {
				ItemTemplate template = mainWeapon.getFusionedItemTemplate();
				List<StatFunction> functions2 = template.getModifiers();
				if (functions2 != null) {
					List<StatFunction> f2 = getFunctions(functions2, stat, mainWeapon);
					if (!f2.isEmpty()) {
						func2 = f2.get(0);
						functions.addAll(f2);
					}
				}
			} else if (offWeapon != null) {
				List<StatFunction> functions2 = offWeapon.getItemTemplate().getModifiers();
				if (functions2 != null) {
					functions.addAll(getFunctions(functions2, stat, offWeapon));
				}
			}

			if (func1 != null && func2 != null) { // for fusioned weapons
				if (Math.abs(func1.getValue()) >= Math.abs(func2.getValue()))
					functions.remove(func2);
				else
					functions.remove(func1);
			}
			if (!functions.isEmpty()) {
				functions.stream().max((f1, f2) -> Integer.compare(f1.getValue(), f2.getValue())).get().apply(stat, calculationTypes);
				functions.clear();
			}
		}
	}

	private List<StatFunction> getFunctions(List<StatFunction> list, Stat2 stat, Item item) {
		List<StatFunction> functions = new ArrayList<>();
		for (StatFunction func : list) {
			if (func.getName() == getName()) {
				StatFunctionProxy func2 = new StatFunctionProxy(item, func);
				if (func2.validate(stat))
					functions.add(func);
			}
		}
		return functions;
	}

	@Override
	public int getPriority() {
		return 60;
	}

}
