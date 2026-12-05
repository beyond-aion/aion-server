package com.aionemu.gameserver.model.stats.calc;

import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.stats.container.StatEnum;

/**
 * @author ATracer
 */
public abstract class Stat2 {

	protected final StatEnum stat;
	private final Creature owner;
	float base;
	float baseRate = 1f;
	float bonus;
	float bonusRate = 1f;
	float fixedBonusRate;
	float finalRate = 1f;
	private boolean absolute;
	private float naturalSpeed = Float.NaN;
	private float upperLimit = Float.MAX_VALUE;
	private float lowerLimit = -Float.MAX_VALUE;

	public Stat2(StatEnum stat, float base, Creature owner) {
		this.stat = stat;
		this.owner = owner;
		this.base = base;
	}

	public final StatEnum getStat() {
		return stat;
	}

	public final int getBase() {
		return (int) (base * this.getBaseRate());
	}

	public final int getBaseWithoutBaseRate() {
		return (int) base;
	}

	public final float getExactBaseWithoutBaseRate() {
		return base;
	}

	public float getExactBonus() {
		return bonus;
	}

	public final void setBase(float base) {
		this.base = base;
	}

	public final float getBaseRate() {
		return baseRate;
	}

	public final void setBaseRate(float rate) {
		this.baseRate = rate;
	}

	public abstract void addToBase(float base);

	public final int getBonus() {
		return (int) bonus;
	}

	public final int getCurrent() {
		return (int) getExactCurrent();
	}

	public final float getExactCurrent() {
		return (base * baseRate + bonus * bonusRate + base * fixedBonusRate) * finalRate;
	}

	public final float getExactCurrentWithoutBonus() {
		return (base * baseRate + base * fixedBonusRate) * finalRate;
	}

	public final float getExactCurrentWithoutFixedBonus() {
		return (base * baseRate + bonus * bonusRate) * finalRate;
	}

	public final void setBonus(float bonus) {
		this.bonus = bonus;
	}

	/**
	 * Overwrites the current value by adjusting the bonus. Bonus and final rates are reset, since the given value already accounts for them.
	 */
	public final void setCurrent(float current) {
		finalRate = 1f;
		bonusRate = 1f;
		bonus = current - getExactCurrentWithoutBonus();
	}

	/**
	 * Absolute values replace the calculated one entirely and are not subject to any cap.
	 */
	public final boolean isAbsolute() {
		return absolute;
	}

	public final void replaceWithAbsolute(int value) {
		if (!absolute && (stat == StatEnum.SPEED || stat == StatEnum.FLY_SPEED)) {
			StatCapUtil.calculateBaseValue(this, owner);
			naturalSpeed = getExactCurrent();
		}
		base = value;
		baseRate = bonusRate = finalRate = 1f;
		bonus = fixedBonusRate = 0;
		absolute = true;
	}

	public final boolean hasMovementSpeedOverride() {
		// Speeds are stored in thousandths of a meter per second.
		return absolute && Math.abs(naturalSpeed - getCurrent()) >= 0.1f;
	}

	public final void setAbsolute(boolean absolute) {
		this.absolute = absolute;
	}

	/**
	 * @return The lowest upper cap set by a cap function, enforced before the stat caps.
	 */
	public final float getUpperLimit() {
		return upperLimit;
	}

	public final void addUpperLimit(float limit) {
		upperLimit = Math.min(upperLimit, limit);
	}

	/**
	 * @return The highest lower cap set by a cap function, enforced after the stat caps.
	 */
	public final float getLowerLimit() {
		return lowerLimit;
	}

	public final void addLowerLimit(float limit) {
		lowerLimit = Math.max(lowerLimit, limit);
	}

	public final float getBonusRate() {
		return bonusRate;
	}

	public final void setBonusRate(float bonusRate) {
		this.bonusRate = bonusRate;
	}

	public abstract void addToBonus(float bonus);

	public void setFixedBonusRate(float fixedBonusRate) {
		this.fixedBonusRate = fixedBonusRate;
	}

	public float getFixedBonusRate() {
		return fixedBonusRate;
	}

	/**
	 * Rate applied to the final value (base and bonus alike), meant for situational penalties which are not part of the stat itself, like the physical
	 * defense loss while flying. Must be set after all stat functions have been applied, since caps are calculated without it.
	 */
	public final void setFinalRate(float finalRate) {
		this.finalRate = finalRate;
	}

	public final float getFinalRate() {
		return finalRate;
	}

	public abstract float calculatePercent(int delta);

	public final Creature getOwner() {
		return owner;
	}

	@Override
	public String toString() {
		return "[" + stat.name() + " base=" + base + ", bonus=" + bonus + "]";
	}

}
