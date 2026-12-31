package com.aionemu.gameserver.model.stats.calc.functions;

import java.util.Set;

import com.aionemu.gameserver.model.stats.calc.Stat2;
import com.aionemu.gameserver.model.stats.calc.StatCapUtil;
import com.aionemu.gameserver.model.stats.container.StatEnum;
import com.aionemu.gameserver.utils.stats.CalculationType;

/**
 * @author kecimis
 */
public class StatAbsFunction extends StatFunction {

	private boolean debuff = false;

	public StatAbsFunction() {
	}

	public StatAbsFunction(StatEnum name, int value, boolean bonus, boolean debuff) {
		super(name, value, bonus);
		this.debuff = debuff;
	}

	/**
	 * @return A copy which applies after the buff variant of an absolute stat, so its value wins when a buff and a debuff set are active at once.
	 */
	public StatAbsFunction asDebuff() {
		return new StatAbsFunction(getName(), getValue(), isBonus(), true);
	}

	/**
	 * Absolute stats replace the value of a stat, so their bonus row is not a modifier: it is the amount granted to the current value once, when the
	 * effect starts (see AbstractAbsoluteStatEffect).
	 */
	public boolean isCurrentValueGrant() {
		return isBonus();
	}

	@Override
	public void apply(Stat2 stat, Set<CalculationType> calculationTypes) {
		if (isCurrentValueGrant())
			return;
		// an absolute casting speed is only shown to the player, cast times keep using the calculated one
		if (getName() == StatEnum.BOOST_CASTING_TIME && !calculationTypes.contains(CalculationType.DISPLAY))
			return;
		StatCapUtil.calculateBaseValue(stat, stat.getOwner()); // the replaced value is remembered with its caps applied
		stat.replaceWithAbsolute(getValue());
	}

	@Override
	public final int getPriority() {
		if (debuff)
			return isBonus() ? 110 : 90;

		return isBonus() ? 100 : 80;
	}

	@Override
	public String toString() {
		return "StatAbsFunction [" + super.toString() + "]";
	}

}
