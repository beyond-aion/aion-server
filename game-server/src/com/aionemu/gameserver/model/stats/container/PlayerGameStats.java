package com.aionemu.gameserver.model.stats.container;

import java.util.OptionalInt;
import java.util.Set;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.configs.main.CustomConfig;
import com.aionemu.gameserver.model.EmotionType;
import com.aionemu.gameserver.model.actions.PlayerMode;
import com.aionemu.gameserver.model.gameobjects.Item;
import com.aionemu.gameserver.model.gameobjects.player.Equipment;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.model.stats.calc.AdditionStat;
import com.aionemu.gameserver.model.stats.calc.Stat2;
import com.aionemu.gameserver.model.stats.calc.StatCapUtil;
import com.aionemu.gameserver.model.templates.item.ItemAttackType;
import com.aionemu.gameserver.model.templates.item.enums.ItemSubType;
import com.aionemu.gameserver.model.templates.ride.RideInfo;
import com.aionemu.gameserver.model.templates.stats.StatsTemplate;
import com.aionemu.gameserver.network.aion.serverpackets.SM_EMOTION;
import com.aionemu.gameserver.network.aion.serverpackets.SM_STATS_INFO;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.stats.CalculationType;

/**
 * @author xavier
 */
public class PlayerGameStats extends CreatureGameStats<Player> {

	private static final ItemAttackType[] attackTypes = ItemAttackType.values();

	private StatsTemplate statsTemplate;
	private int cachedAttackSpeed, cachedMaxFp, cachedMaxDp;
	private boolean cachedMaxFpAbsolute;
	private int maxDamageChance;
	private float minDamageRatio;
	private float skillEfficiency;

	public PlayerGameStats(Player owner) {
		super(owner);
		updateStatsTemplate();
	}

	@Override
	protected void onStatsChange(Effect effect) {
		super.onStatsChange(effect);
		checkMaxFpChanged();
		checkMaxDpChanged();
		updateStatsVisually();
		checkSpeedStats();
	}

	private synchronized void checkMaxFpChanged() {
		Stat2 maxFp = getFlyTime();
		int oldMaxFp = cachedMaxFp;
		int newMaxFp = cachedMaxFp = maxFp.getCurrent();
		boolean scale = !cachedMaxFpAbsolute && !maxFp.isAbsolute();
		cachedMaxFpAbsolute = maxFp.isAbsolute();
		if (oldMaxFp != 0 && oldMaxFp != newMaxFp)
			owner.getLifeStats().onMaxFpChanged(oldMaxFp, newMaxFp, scale);
	}

	private synchronized void checkMaxDpChanged() {
		int oldMaxDp = cachedMaxDp;
		int newMaxDp = cachedMaxDp = getMaxDp().getCurrent();
		if (oldMaxDp != 0 && oldMaxDp != newMaxDp)
			owner.getCommonData().onMaxDpChanged(newMaxDp);
	}

	public void updateStatsAndSpeedVisually() {
		onStatsChange(null);
	}

	public void updateStatsVisually() {
		updateStatInfo();
	}

	@Override
	protected boolean checkSpeedStats() {
		boolean speedChanged = super.checkSpeedStats();
		int currentAttackSpeed = getAttackSpeed().getCurrent();
		if (currentAttackSpeed != cachedAttackSpeed) {
			if (!speedChanged) // prevent double packet broadcast (super.checkSpeedStats() already broadcasts on true)
				updateSpeedInfo();
			cachedAttackSpeed = currentAttackSpeed;
			return true;
		}
		return speedChanged;
	}

	@Override
	public StatsTemplate getStatsTemplate() {
		return statsTemplate;
	}

	public void updateStatsTemplate() {
		this.statsTemplate = owner.getPlayerClass().createStatsTemplate(owner.getLevel());
	}

	public ItemAttackType getAbsoluteAttackType() {
		int type = getStat(StatEnum.ATTACK_TYPE, -1).getCurrent();
		return type >= 0 && type < attackTypes.length ? attackTypes[type] : null;
	}

	public Stat2 getHitCount() {
		return getStat(StatEnum.HIT_COUNT, getBaseHitCount());
	}

	public int getBaseHitCount() {
		Item mainHandWeapon = owner.getEquipment().getMainHandWeapon();
		return mainHandWeapon == null ? 0 : mainHandWeapon.getItemTemplate().getWeaponStats().getHitCount();
	}

	/**
	 * @return The number of hits of the off hand weapon, which gets the same bonuses as the main hand one. Zero if there is no off hand weapon.
	 */
	public Stat2 getOffHandHitCount() {
		Item offHandWeapon = getOffHandAttackWeapon();
		if (offHandWeapon == null)
			return new AdditionStat(StatEnum.HIT_COUNT, 0, owner);
		return getStat(StatEnum.HIT_COUNT, offHandWeapon.getItemTemplate().getWeaponStats().getHitCount());
	}

	public int getBaseOffHandHitCount() {
		Item offHandWeapon = getOffHandAttackWeapon();
		return offHandWeapon == null ? 0 : offHandWeapon.getItemTemplate().getWeaponStats().getHitCount();
	}

	/**
	 * @return The weapon in the off hand, or null if it holds a shield or the main hand holds a two-handed weapon.
	 */
	public Item getOffHandAttackWeapon() {
		Item weapon = owner.getEquipment().getOffHandWeapon();
		return weapon != null && weapon.getItemTemplate().isWeapon() ? weapon : null;
	}

	public Stat2 getMaxDp() {
		return getStat(StatEnum.MAXDP, 4000);
	}

	public Stat2 getFlyTime() {
		return getStat(StatEnum.FLY_TIME, CustomConfig.BASE_FLYTIME);
	}

	@Override
	public int getBaseAttackSpeed() {
		int base = 1500;
		Item mainHandWeapon = owner.getEquipment().getMainHandWeapon();
		if (mainHandWeapon != null) {
			base = mainHandWeapon.getItemTemplate().getWeaponStats().getAttackSpeed();
			Item offWeapon = owner.getEquipment().getOffHandWeapon();
			if (offWeapon == mainHandWeapon)
				offWeapon = null;
			if (offWeapon != null)
				base += offWeapon.getItemTemplate().getWeaponStats().getAttackSpeed() / 4;
		}
		return base;
	}

	@Override
	public Stat2 getMovementSpeed() {
		Stat2 movementSpeed;
		StatsTemplate pst = getStatsTemplate();
		if (owner.isInPlayerMode(PlayerMode.RIDE)) {
			RideInfo ride = owner.ride;
			StatEnum statEnum;
			float speed;
			if (owner.isInState(CreatureState.FLYING)) {
				statEnum = StatEnum.FLY_SPEED;
				speed = ride.getFlySpeed();
			} else {
				statEnum = StatEnum.SPEED;
				speed = owner.isInSprintMode() ? ride.getSprintSpeed() : ride.getMoveSpeed();
			}
			movementSpeed = new AdditionStat(statEnum, Math.round(speed * 1000), owner);
			StatCapUtil.calculateBaseValue(movementSpeed, owner);
		} else if (owner.isInFlyingState())
			movementSpeed = getStat(StatEnum.FLY_SPEED, Math.round(pst.getFlySpeed() * 1000));
		else if (owner.isInState(CreatureState.FLYING) && !owner.isInState(CreatureState.RESTING))
			movementSpeed = new AdditionStat(StatEnum.SPEED, 12000, owner); // glide speed is fixed, no stat function applies to it
		else if (owner.isInState(CreatureState.WALK_MODE) && !owner.isInAttackMode()) // walk mode has no effect in combat
			movementSpeed = getStat(StatEnum.SPEED, Math.round(pst.getWalkSpeed() * 1000));
		else
			movementSpeed = getStat(StatEnum.SPEED, Math.round(pst.getRunSpeed() * 1000));
		return movementSpeed;
	}

	@Override
	public Stat2 getAttackRange() {
		int base = 1500;
		int minWeaponRange = Integer.MAX_VALUE;
		Equipment equipment = owner.getEquipment();
		Item mainHandWeapon = equipment.getMainHandWeapon();
		Item offHandWeapon = equipment.getOffHandWeapon();
		if (mainHandWeapon != null)
			minWeaponRange = mainHandWeapon.getItemTemplate().getWeaponStats().getAttackRange();
		if (offHandWeapon != null && !equipment.isShieldEquipped())
			minWeaponRange = Math.min(minWeaponRange, offHandWeapon.getItemTemplate().getWeaponStats().getAttackRange());
		return getStat(StatEnum.ATTACK_RANGE, minWeaponRange == Integer.MAX_VALUE ? base : minWeaponRange);
	}

	/**
	 * @return The distance in thousandths of a meter the target must be away at least to be auto attacked.
	 */
	public Stat2 getAttackGap() {
		Item mainHandWeapon = owner.getEquipment().getMainHandWeapon();
		return getStat(StatEnum.ATTACK_GAP, mainHandWeapon == null ? 0 : Math.round(mainHandWeapon.getItemTemplate().getAttackGap() * 1000));
	}

	@Override
	public Stat2 getParry() {
		int base = getStatsTemplate().getParry();
		Item mainHandWeapon = owner.getEquipment().getMainHandWeapon();
		if (mainHandWeapon != null) {
			base += mainHandWeapon.getItemTemplate().getWeaponStats().getParry();
		}
		return getStat(StatEnum.PARRY, base);
	}

	@Override
	public Stat2 getMainHandPAttack(Set<CalculationType> calculationTypes) {
		Stat2 absoluteAttack = getAbsoluteAttack(StatEnum.PHYSICAL_ATTACK, true, calculationTypes);
		if (absoluteAttack != null)
			return absoluteAttack;
		float base = getStatsTemplate().getAttack();
		Equipment equipment = owner.getEquipment();
		Item mainHandWeapon = equipment.getMainHandWeapon();
		if (mainHandWeapon != null) {
			if (mainHandWeapon.getItemTemplate().getAttackType().isMagical())
				return new AdditionStat(StatEnum.PHYSICAL_ATTACK, 0, owner);
			if (calculationTypes.contains(CalculationType.DISPLAY)) {
				base = mainHandWeapon.getItemTemplate().getWeaponStats().getMeanDamage();
			} else {
				base = Rnd.get(mainHandWeapon.getItemTemplate().getWeaponStats().getMinDamage(),
						mainHandWeapon.getItemTemplate().getWeaponStats().getMaxDamage());
			}
			if (calculationTypes.contains(CalculationType.APPLY_POWER_SHARD_DAMAGE)) {
				base += getPowerShardDamage(true, calculationTypes.contains(CalculationType.REMOVE_POWER_SHARD));
			}
		}
		Stat2 stat = getStat(StatEnum.PHYSICAL_ATTACK, base, copyWith(calculationTypes, CalculationType.MAIN_HAND));
		return applyStatFunctions(StatEnum.MAIN_HAND_POWER, stat, calculationTypes);
	}

	public final Stat2 getOffHandPAttack(CalculationType... calculationTypes) {
		return getOffHandPAttack(toSet(calculationTypes));
	}

	public Stat2 getOffHandPAttack(Set<CalculationType> calculationTypes) {
		Stat2 absoluteAttack = getAbsoluteAttack(StatEnum.PHYSICAL_ATTACK, false, calculationTypes);
		if (absoluteAttack != null)
			return absoluteAttack;
		Equipment equipment = owner.getEquipment();
		Item offHandWeapon = equipment.getOffHandWeapon();
		if (offHandWeapon != null && !offHandWeapon.equals(equipment.getMainHandWeapon()) && offHandWeapon.getItemTemplate().isWeapon()) {
			float base;
			if (calculationTypes.contains(CalculationType.DISPLAY)) {
				base = offHandWeapon.getItemTemplate().getWeaponStats().getMeanDamage();
			} else {
				base = Rnd.get(offHandWeapon.getItemTemplate().getWeaponStats().getMinDamage(),
						offHandWeapon.getItemTemplate().getWeaponStats().getMaxDamage());
			}
			if (calculationTypes.contains(CalculationType.APPLY_POWER_SHARD_DAMAGE))
				base += getPowerShardDamage(false, calculationTypes.contains(CalculationType.REMOVE_POWER_SHARD));
			Stat2 stat = getStat(StatEnum.PHYSICAL_ATTACK, base, copyWith(calculationTypes, CalculationType.OFF_HAND));
			if (calculationTypes.contains(CalculationType.DISPLAY)) {
				stat.setBaseRate(stat.getBaseRate() * getOffHandDamageRatio());
				stat.setBonusRate(stat.getBonusRate() * getOffHandDamageRatio());
			}
			return applyStatFunctions(StatEnum.OFF_HAND_POWER, stat, calculationTypes);
		}
		return new AdditionStat(StatEnum.PHYSICAL_ATTACK, 0, owner);
	}

	@Override
	public Stat2 getMainHandMAttack(Set<CalculationType> calculationTypes) {
		Stat2 absoluteAttack = getAbsoluteAttack(StatEnum.MAGICAL_ATTACK, true, calculationTypes);
		if (absoluteAttack != null)
			return absoluteAttack;
		float base = getStatsTemplate().getMagicalAttack();
		Equipment equipment = owner.getEquipment();
		Item mainHandWeapon = equipment.getMainHandWeapon();
		if (mainHandWeapon != null) {
			if (!mainHandWeapon.getItemTemplate().getAttackType().isMagical())
				return new AdditionStat(StatEnum.MAGICAL_ATTACK, 0, owner);
			base = mainHandWeapon.getItemTemplate().getWeaponStats().getMeanDamage();
			if (calculationTypes.contains(CalculationType.APPLY_POWER_SHARD_DAMAGE))
				base += getPowerShardDamage(true, calculationTypes.contains(CalculationType.REMOVE_POWER_SHARD));
		}
		Stat2 stat = getStat(StatEnum.MAGICAL_ATTACK, base, copyWith(calculationTypes, CalculationType.MAIN_HAND));
		return applyStatFunctions(StatEnum.MAIN_HAND_POWER, stat, calculationTypes);
	}

	public final Stat2 getOffHandMAttack(CalculationType... calculationTypes) {
		return getOffHandMAttack(toSet(calculationTypes));
	}

	public Stat2 getOffHandMAttack(Set<CalculationType> calculationTypes) {
		Stat2 absoluteAttack = getAbsoluteAttack(StatEnum.MAGICAL_ATTACK, false, calculationTypes);
		if (absoluteAttack != null)
			return absoluteAttack;
		Equipment equipment = owner.getEquipment();
		Item offHandWeapon = equipment.getOffHandWeapon();
		if (offHandWeapon != null && !offHandWeapon.equals(equipment.getMainHandWeapon()) && offHandWeapon.getItemTemplate().isWeapon()) {
			float base = offHandWeapon.getItemTemplate().getWeaponStats().getMeanDamage();
			if (calculationTypes.contains(CalculationType.APPLY_POWER_SHARD_DAMAGE))
				base += getPowerShardDamage(false, calculationTypes.contains(CalculationType.REMOVE_POWER_SHARD));
			Stat2 stat = getStat(StatEnum.MAGICAL_ATTACK, base, copyWith(calculationTypes, CalculationType.OFF_HAND));
			if (calculationTypes.contains(CalculationType.DISPLAY)) {
				stat.setBaseRate(stat.getBaseRate() * getOffHandDamageRatio());
				stat.setBonusRate(stat.getBonusRate() * getOffHandDamageRatio());
			}
			return applyStatFunctions(StatEnum.OFF_HAND_POWER, stat, calculationTypes);
		}
		return new AdditionStat(StatEnum.MAGICAL_ATTACK, 0, owner);
	}

	/**
	 * @return True if an absolute stat set replaces the weapon damage.
	 */
	public boolean hasAbsoluteWeaponDamage() {
		return getStat(StatEnum.MIN_DAMAGES, 0).isAbsolute();
	}

	public OptionalInt rollAbsoluteWeaponDamage() {
		Stat2 minDamage = getStat(StatEnum.MIN_DAMAGES, 0);
		if (!minDamage.isAbsolute())
			return OptionalInt.empty();
		int min = minDamage.getCurrent();
		return OptionalInt.of(Rnd.get(min, getAbsoluteMaxDamage(min)));
	}

	/**
	 * @return The attack an absolute stat set gives instead of the weapons, or null if no set replaces the weapon damage. Only the school the set names
	 *         gets it, and the weapon, its power shards and all attack modifiers are left out. The off hand contributes no damage.
	 */
	private Stat2 getAbsoluteAttack(StatEnum stat, boolean mainHand, Set<CalculationType> calculationTypes) {
		Stat2 minDamage = getStat(StatEnum.MIN_DAMAGES, 0);
		if (!minDamage.isAbsolute())
			return null;
		int damage = 0;
		if (mainHand && owner.getAttackType().isMagical() == (stat == StatEnum.MAGICAL_ATTACK)) {
			int min = minDamage.getCurrent();
			int max = getAbsoluteMaxDamage(min);
			damage = calculationTypes.contains(CalculationType.DISPLAY) ? (min + max) / 2 : Rnd.get(min, max);
		}
		Stat2 attack = new AdditionStat(stat, damage, owner);
		attack.setAbsolute(true);
		return attack;
	}

	private int getAbsoluteMaxDamage(int min) {
		return Math.max(min, getStat(StatEnum.MAX_DAMAGES, 0).getCurrent());
	}

	@Override
	public Stat2 getMainHandPCritical() {
		int base = getStatsTemplate().getPcrit();
		Equipment equipment = owner.getEquipment();
		Item mainHandWeapon = equipment.getMainHandWeapon();
		if (mainHandWeapon != null && !mainHandWeapon.getItemTemplate().getAttackType().isMagical()) {
			base += mainHandWeapon.getItemTemplate().getWeaponStats().getCritical();
		}
		return getStat(StatEnum.PHYSICAL_CRITICAL, base);
	}

	public Stat2 getOffHandPCritical() {
		Equipment equipment = owner.getEquipment();
		Item offHandWeapon = equipment.getOffHandWeapon();
		if (offHandWeapon != null && !offHandWeapon.equals(equipment.getMainHandWeapon()) && offHandWeapon.getItemTemplate().isWeapon()
			&& !offHandWeapon.getItemTemplate().getAttackType().isMagical()) {
			int base = getStatsTemplate().getPcrit();
			base += offHandWeapon.getItemTemplate().getWeaponStats().getCritical();
			return getStat(StatEnum.PHYSICAL_CRITICAL, base);
		}
		return new AdditionStat(StatEnum.PHYSICAL_CRITICAL, 0, owner);
	}

	@Override
	public Stat2 getMainHandPAccuracy() {
		int base = getStatsTemplate().getAccuracy();
		Item mainHandWeapon = owner.getEquipment().getMainHandWeapon();
		if (mainHandWeapon != null) {
			base += mainHandWeapon.getItemTemplate().getWeaponStats().getPhysicalAccuracy();
		}
		return getStat(StatEnum.PHYSICAL_ACCURACY, base);
	}

	public Stat2 getOffHandPAccuracy() {
		Equipment equipment = owner.getEquipment();
		Item offHandWeapon = equipment.getOffHandWeapon();
		if (offHandWeapon != null && !offHandWeapon.equals(equipment.getMainHandWeapon()) && offHandWeapon.getItemTemplate().isWeapon()) {
			int base = getStatsTemplate().getAccuracy();
			base += offHandWeapon.getItemTemplate().getWeaponStats().getPhysicalAccuracy();
			return getStat(StatEnum.PHYSICAL_ACCURACY, base);
		}
		return new AdditionStat(StatEnum.PHYSICAL_ACCURACY, 0, owner);
	}

	@Override
	public Stat2 getMBoost() {
		int base = getStatsTemplate().getMagicBoost();
		Item mainHandWeapon = owner.getEquipment().getMainHandWeapon();
		if (mainHandWeapon != null) {
			base += mainHandWeapon.getItemTemplate().getWeaponStats().getBoostMagicalSkill();
		}
		return getStat(StatEnum.BOOST_MAGICAL_SKILL, base);
	}

	@Override
	public Stat2 getMAccuracy() {
		int base = getStatsTemplate().getMacc();
		Item mainHandWeapon = owner.getEquipment().getMainHandWeapon();
		if (mainHandWeapon != null) {
			base += mainHandWeapon.getItemTemplate().getWeaponStats().getMagicalAccuracy();
		}
		return getStat(StatEnum.MAGICAL_ACCURACY, base);
	}

	@Override
	public Stat2 getMCritical() {
		int base = getStatsTemplate().getMcrit();
		Item mainHandWeapon = owner.getEquipment().getMainHandWeapon();
		if (mainHandWeapon != null && mainHandWeapon.getItemTemplate().getAttackType().isMagical()) {
			base += mainHandWeapon.getItemTemplate().getWeaponStats().getCritical();
		}
		return getStat(StatEnum.MAGICAL_CRITICAL, base);
	}

	@SuppressWarnings("lossy-conversions")
	@Override
	public Stat2 getHpRegenRate() {
		int base = owner.getLevel() + 3;
		if (owner.isInState(CreatureState.RESTING))
			base *= 8;
		base *= getHealth().getCurrent() / 100f;
		return getStat(StatEnum.REGEN_HP, base);
	}

	@SuppressWarnings("lossy-conversions")
	@Override
	public Stat2 getMpRegenRate() {
		int base = owner.getLevel() + 8;
		if (owner.isInState(CreatureState.RESTING))
			base *= 8;
		base *= getWill().getCurrent() / 100f;
		return getStat(StatEnum.REGEN_MP, base);
	}

	@Override
	public void updateStatInfo() {
		PacketSendUtility.sendPacket(owner, new SM_STATS_INFO(owner));
	}

	@Override
	public void updateSpeedInfo() {
		owner.getMoveController().onSpeedInfoSent();
		PacketSendUtility.broadcastToSightedPlayers(owner, new SM_EMOTION(owner, EmotionType.CHANGE_SPEED), true);
	}

	public int getHealthDependentAdditionalHp() {
		return calculateBaseStatDependentAdditionalValue(getHealth(), owner.getPlayerClass().getHealthMultiplier());
	}

	public int getWillDependentAdditionalMp() {
		return calculateBaseStatDependentAdditionalValue(getWill(), owner.getPlayerClass().getWillMultiplier());
	}

	public int getAgilityDependentAdditionalBaseBlock() {
		return calculateBaseStatDependentAdditionalValue(getAgility(), owner.getPlayerClass().getAgilityMultiplier());
	}

	public int getAgilityDependentAdditionalBaseParry() {
		return calculateBaseStatDependentAdditionalValue(getAgility(), owner.getPlayerClass().getAgilityMultiplier());
	}

	public int getAgilityDependentAdditionalBaseEvasion() {
		return calculateBaseStatDependentAdditionalValue(getAgility(), owner.getPlayerClass().getAgilityMultiplier());
	}

	public int getAccuracyDependentAdditionalBasePhysicalAccuracy() {
		return calculateBaseStatDependentAdditionalValue(getAccuracy(), owner.getPlayerClass().getAccuracyMultiplier());
	}

	public int getAccuracyDependentAdditionalBasePhysicalCritical() {
		return calculateBaseStatDependentAdditionalValue(getAccuracy(), owner.getPlayerClass().getAccuracyMultiplier()/20);
	}

	private int calculateBaseStatDependentAdditionalValue(Stat2 baseStat, int multiplier) {
		return (int) ((baseStat.getCurrent() - 100) / 100f * multiplier);
	}

	private int getPowerShardDamage(boolean mainHand, boolean removePowerShards) {
		if (owner.isInState(CreatureState.POWERSHARD)) {
			Equipment equipment = owner.getEquipment();
			Item weapon = mainHand ? equipment.getMainHandWeapon() : equipment.getOffHandWeapon();
			Item firstShard = equipment.getMainHandPowerShard();
			Item secondShard = equipment.getOffHandPowerShard();
			if (weapon != null && weapon.getItemTemplate().getItemSubType() != ItemSubType.SHIELD) {
				int dmg = 0;
				if (mainHand) {
					if (firstShard != null) {
						dmg = firstShard.getItemTemplate().getWeaponBoost();
						if (removePowerShards)
							owner.getEquipment().usePowerShard(firstShard, 1);
					}
					if (weapon.getItemTemplate().isTwoHandWeapon() && secondShard != null) {
						dmg += secondShard.getItemTemplate().getWeaponBoost();
						if (removePowerShards)
							owner.getEquipment().usePowerShard(secondShard, 1);
					}
				} else if (secondShard != null) {
					dmg = secondShard.getItemTemplate().getWeaponBoost();
					if (removePowerShards)
						owner.getEquipment().usePowerShard(secondShard, 1);
				}
				return dmg;
			}
		}
		return 0;
	}

	public float getSkillEfficiency() {
		return skillEfficiency;
	}

	public int getMaxDamageChance() {
		return maxDamageChance;
	}

	public float getMinDamageRatio() {
		return minDamageRatio;
	}

	public void setSkillEfficiency(float skillEfficiency) {
		this.skillEfficiency = skillEfficiency;
	}

	public void setMaxDamageChance(int maxDamageChance) {
		this.maxDamageChance = maxDamageChance;
	}

	public void setMinDamageRatio(float minDamageRatio) {
		this.minDamageRatio = minDamageRatio;
	}

	public float getOffHandDamageRatio() {
		return getMinDamageRatio() * (1 - getMaxDamageChance() / 1000f) + getMaxDamageChance() / 1000f;
	}
}
