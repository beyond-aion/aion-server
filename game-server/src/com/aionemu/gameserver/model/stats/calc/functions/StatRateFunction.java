package com.aionemu.gameserver.model.stats.calc.functions;

import java.util.Set;

import com.aionemu.gameserver.model.stats.calc.Stat2;
import com.aionemu.gameserver.model.stats.container.StatEnum;
import com.aionemu.gameserver.utils.stats.CalculationType;

/**
 * @author ATracer
 */
public class StatRateFunction extends StatFunction {

	public StatRateFunction() {
	}

	public StatRateFunction(StatEnum name, int value, boolean bonus) {
		super(name, value, bonus);
	}

	@Override
	public void apply(Stat2 stat, Set<CalculationType> calculationTypes) {
		if (isBonus()) {
			stat.addToBonus(stat.getBaseWithoutBaseRate() * getValue() / 100f);
		} else {
			stat.setBase(stat.getBaseWithoutBaseRate() * stat.calculatePercent(getValue()));
		}
	}

	@Override
	public final int getPriority() {
		return isBonus() ? 50 : 20;
	}

	@Override
	public String toString() {
		return "StatRateFunction [" + super.toString() + "]";
	}

}
