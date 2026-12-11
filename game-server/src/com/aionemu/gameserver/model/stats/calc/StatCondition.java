package com.aionemu.gameserver.model.stats.calc;

import com.aionemu.gameserver.model.stats.calc.functions.IStatFunction;

/**
 * @author ATracer
 */
public interface StatCondition {

	/**
	 * Validate that function should be applied to the stat
	 * 
	 */
	boolean validate(Stat2 stat, IStatFunction statFunction);
}
