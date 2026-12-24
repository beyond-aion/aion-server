package com.aionemu.gameserver.model.stats.calc.functions;

import java.util.Set;

import com.aionemu.gameserver.model.stats.calc.Stat2;
import com.aionemu.gameserver.model.stats.container.StatEnum;
import com.aionemu.gameserver.utils.stats.CalculationType;

/**
 * Keeps a stat on one side of the cap {@code base * percent / 100 + value}. An upper cap is enforced before the stat caps and therefore obeys them, a
 * lower cap after them and therefore overrides them. Absolute stats ignore both.
 */
public class StatCapFunction extends StatFunction {

	private final Bound bound;
	private final int percent;

	public StatCapFunction(StatEnum name, Bound bound, int value) {
		this(name, bound, value, 0);
	}

	public StatCapFunction(StatEnum name, Bound bound, int value, int percent) {
		super(name, value, false);
		this.bound = bound;
		this.percent = percent;
	}

	@Override
	public void apply(Stat2 stat, Set<CalculationType> calculationTypes) {
		float cap = stat.getExactBaseWithoutBaseRate() * percent / 100f + getValue();
		if (bound == Bound.UPPER)
			stat.addUpperLimit(cap);
		else
			stat.addLowerLimit(cap);
	}

	@Override
	public final int getPriority() {
		return 75;
	}

	@Override
	public String toString() {
		return "StatCapFunction [bound=" + bound + ", percent=" + percent + ", " + super.toString() + "]";
	}

	public enum Bound {
		UPPER,
		LOWER
	}

}
