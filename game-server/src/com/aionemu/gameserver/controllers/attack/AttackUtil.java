package com.aionemu.gameserver.controllers.attack;

import java.util.*;

import org.slf4j.LoggerFactory;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.controllers.observer.OneTimeBoostSkillAttack;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.SkillElement;
import com.aionemu.gameserver.model.gameobjects.*;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.items.ItemSlot;
import com.aionemu.gameserver.model.items.NpcEquippedGear;
import com.aionemu.gameserver.model.stats.container.StatEnum;
import com.aionemu.gameserver.model.templates.item.ItemAttackType;
import com.aionemu.gameserver.model.templates.item.enums.ItemGroup;
import com.aionemu.gameserver.model.templates.npc.NpcTemplate;
import com.aionemu.gameserver.skillengine.effect.*;
import com.aionemu.gameserver.skillengine.effect.modifier.ActionModifier;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.skillengine.model.EffectReserved;
import com.aionemu.gameserver.skillengine.model.EffectReserved.ResourceType;
import com.aionemu.gameserver.skillengine.model.HitType;
import com.aionemu.gameserver.skillengine.model.SkillType;
import com.aionemu.gameserver.utils.stats.CalculationType;
import com.aionemu.gameserver.utils.stats.StatFunctions;

/**
 * @author ATracer
 */
public class AttackUtil {

	private static final float ABSOLUTE_WEAPON_DAMAGE_CRITICAL_MULTIPLIER = 1.7f;
	private static final int MAX_HITS_PER_ATTACK = 16;

	/**
	 * This method calculates the physical attack status and damage in the following order: <br>
	 * 1. calculate status<br>
	 * 2. calculate main & off hand damage<br>
	 * 3. apply stat modifiers<br>
	 * 4. resolve shields, then add any additional hits<br>
	 * @param attacker Creature attacking
	 * @param attacked Creature being attacked
	 * @param calculationTypes
	 * @return {@code List<AttackResult>} containing the results for each hand
	 */
	public static List<AttackResult> calculatePhysAttackResult(Creature attacker, Creature attacked, Set<CalculationType> calculationTypes) {
		AttackStatus attackStatus = calculatePhysicalStatus(attacker, attacked, true, 0, 100, false, false);
		List<AttackResult> attackResultList = StatFunctions.calculateAttackDamage(attacker, SkillElement.NONE, attackStatus, calculationTypes);
		adjustDamageByStatModifiers(attacker, attacked, attackStatus, attackResultList, SkillElement.NONE);
		finishAutoAttack(attacker, attacked, attackResultList);
		return attackResultList;
	}

	public static void adjustDamageByStatModifiers(Creature attacker, Creature attacked, AttackStatus status, List<AttackResult> attackResultList, SkillElement element) {
		float mainMultiplier = 1;
		float offMultiplier = 1;
		int reduceMax = Integer.MAX_VALUE;
		float reduceRatio = 0;
		switch (AttackStatus.getBaseStatus(status)) {
			case DODGE:
			case RESIST:
				return;
			case BLOCK:
				if (attacked instanceof Player p) {
					Item shield = p.getEquipment().getEquippedShield();
					if (shield != null) {
						reduceMax = shield.getItemTemplate().getWeaponStats().getReduceMax();
						reduceRatio = attacked.getGameStats().getReverseStat(StatEnum.DAMAGE_REDUCE, 100).getCurrent() / 100f;
					}
				} else {
					reduceRatio = 10; // NPCs reduce damage by min. 10%. TODO: Implement blocking for npcs without shield + check ratio for different npcs
				}
				break;
			case PARRY:
				mainMultiplier *= 0.6f;
				offMultiplier *= 0.6f;
				break;
		}

		if (status.isCritical()) {
			mainMultiplier = 1.5f;
			boolean absoluteDamage = hasAbsoluteWeaponDamage(attacker);
			if (absoluteDamage) {
				mainMultiplier = ABSOLUTE_WEAPON_DAMAGE_CRITICAL_MULTIPLIER;
				offMultiplier = ABSOLUTE_WEAPON_DAMAGE_CRITICAL_MULTIPLIER;
			} else if (element == SkillElement.NONE) {
				ItemGroup mainHandGroup = getWeaponGroup(attacker, true);
				if (mainHandGroup != null) {
					mainMultiplier = getWeaponMultiplier(mainHandGroup);
					ItemGroup offHandGroup = getWeaponGroup(attacker, false);
					if (offHandGroup != null) {
						offMultiplier = getWeaponMultiplier(offHandGroup);
					}
				}
			} else if (attacker instanceof Player)
				offMultiplier = mainMultiplier;
			if (attacked instanceof Player) {
				StatEnum fortitude = element == SkillElement.NONE ? StatEnum.PHYSICAL_CRITICAL_DAMAGE_REDUCE : StatEnum.MAGICAL_CRITICAL_DAMAGE_REDUCE;
				float reduction = attacked.getGameStats().getStat(fortitude, 0).getCurrent() / 1000f;
				mainMultiplier = Math.max(1f, mainMultiplier - reduction);
				// Ordinary physical off-hand criticals gain damage from the target's strike fortitude.
				offMultiplier = Math.max(1f, offMultiplier + (element == SkillElement.NONE && !absoluteDamage ? reduction : -reduction));
			}
		}

		int maxListIndex = Math.min(attackResultList.size(), 2);
		if (maxListIndex < attackResultList.size()) // should never happen but log just in case
			LoggerFactory.getLogger(AttackUtil.class).warn("attackResultList has more elements than expected ({})", attackResultList.size());
		for (int i = 0; i < maxListIndex; i++) {
			float damageMultiplier = i == 0 ? mainMultiplier : offMultiplier;
			boolean isPhysical = element == SkillElement.NONE;
			StatEnum attackStat = isPhysical ? StatEnum.PHYSICAL_ATTACK : StatEnum.MAGICAL_ATTACK;
			StatEnum defenseStat = isPhysical ? StatEnum.PHYSICAL_DEFENSE : StatEnum.MAGICAL_DEFEND;
			float defenseStatValue = isPhysical ? attacked.getGameStats().getPDef().getCurrent() : attacked.getGameStats().getMDef().getCurrent();
			float defense = StatFunctions.adjustStatByMovementModifier(attacked, defenseStat, defenseStatValue);
			float damage = attackResultList.get(i).getDamage() - (defense / 10);
			damage *= damageMultiplier;
			damage = StatFunctions.adjustStatByMovementModifier(attacker, attackStat, damage);
			if (reduceRatio > 0) {
				float dmgToReduce = damage - (damage * reduceRatio);
				if (dmgToReduce > reduceMax) {
					dmgToReduce = reduceMax;
				}
				damage -= dmgToReduce;
			}
			damage = StatFunctions.adjustDamageByPvpOrPveModifiers(attacker, attacked, damage, 0, false, element);
			if (damage < 1) {
				damage = 1;
			}
			attackResultList.get(i).setDamage(damage);
		}
	}

	private static void finishAutoAttack(Creature attacker, Creature attacked, List<AttackResult> attackList) {
		int firstHitCount = attackList.size();
		int mainDamage = firstHitCount == 0 ? 0 : attackList.getFirst().getDamage();
		int offDamage = firstHitCount < 2 ? 0 : attackList.get(1).getDamage();
		modifyDamageByNpcAi(attacker, attacked, attackList);
		attacked.getObserveController().checkShieldStatus(attackList, null, attacker);
		if (!(attacker instanceof Player player) || firstHitCount == 0 || attackList.getFirst().getDamage() < 9
			|| firstHitCount > 1 && attackList.get(1).getDamage() < 9)
			return;

		int mainHits = rollAdditionalHits(player.getGameStats().getHitCount().getCurrent());
		int offHits = firstHitCount < 2 ? 0 : rollAdditionalHits(player.getGameStats().getOffHandHitCount().getCurrent());
		// The first hits determine eligibility after shields, but the follow-up damage uses the amounts before absorption.
		for (int i = 0; i < Math.max(mainHits, offHits) && attackList.size() < MAX_HITS_PER_ATTACK; i++) {
			if (i < mainHits)
				attackList.add(new AttackResult(Math.max(1, mainDamage / 10), AttackStatus.NORMALHIT, attackList.getFirst().getHitType()));
			if (i < offHits && attackList.size() < MAX_HITS_PER_ATTACK)
				attackList.add(new AttackResult(Math.max(1, offDamage / 10), AttackStatus.OFFHAND_NORMALHIT, attackList.get(1).getHitType()));
		}
		if (attackList.size() > firstHitCount)
			modifyDamageByNpcAi(attacker, attacked, attackList.subList(firstHitCount, attackList.size()));
	}

	private static int rollAdditionalHits(int hitCount) {
		return hitCount > 1 ? Rnd.get(1, hitCount) - 1 : 0;
	}

	private static void modifyDamageByNpcAi(Creature attacker, Creature attacked, List<AttackResult> attackStatus) {
		if (!(attacker instanceof Npc || attacked instanceof Npc))
			return;
		for (AttackResult status : attackStatus) {
			float modifiedDamage = status.getDamage();
			if (attacker instanceof Npc)
				modifiedDamage = attacker.getAi().modifyOwnerDamage(modifiedDamage, attacked, null);
			if (attacked instanceof Npc)
				modifiedDamage = attacked.getAi().modifyDamage(attacker, modifiedDamage, null);
			status.setDamage(modifiedDamage);
		}
	}

	private static float calculateBlockedDamage(Creature attacked, float damage) {
		int reduceStat = attacked.getGameStats().getReverseStat(StatEnum.DAMAGE_REDUCE, 100).getCurrent();
		float reduceVal = damage - (damage * reduceStat / 100);
		if (attacked instanceof Player) {
			Item shield = ((Player) attacked).getEquipment().getEquippedShield();
			if (shield != null) {
				int reduceMax = shield.getItemTemplate().getWeaponStats().getReduceMax();
				if (reduceMax > 0 && reduceMax < reduceVal)
					reduceVal = reduceMax;
			}
		}
		return damage - reduceVal;
	}

	private static float calculateWeaponCritical(SkillElement element, Creature attacker, Creature attacked, float damage, int critAddDmg,
		StatEnum fortitude) {
		float coefficient = 1.5f;
		if (element == SkillElement.NONE) {
			ItemGroup group = getWeaponGroup(attacker, true);
			if (hasAbsoluteWeaponDamage(attacker))
				coefficient = ABSOLUTE_WEAPON_DAMAGE_CRITICAL_MULTIPLIER;
			else if (group != null)
				coefficient = getWeaponMultiplier(group);
		}

		if (attacked instanceof Player)
			coefficient -= attacked.getGameStats().getStat(fortitude, 0).getCurrent() / 1000f;

		// add critical add dmg
		coefficient += critAddDmg / 100f;
		return damage * Math.max(1f, coefficient);
	}

	private static boolean hasAbsoluteWeaponDamage(Creature attacker) {
		return attacker instanceof Player player && player.getGameStats().hasAbsoluteWeaponDamage();
	}

	private static float getWeaponMultiplier(ItemGroup group) {
		return switch (group) {
			case DAGGER -> 2.3f;
			case SWORD -> 2.2f;
			case MACE -> 2f;
			case GREATSWORD, POLEARM -> 1.8f;
			case STAFF, BOW -> 1.7f;
			default -> 1.5f;
		};
	}

	public static void calculateSkillResult(Effect effect, int skillDamage, DamageEffect template, boolean ignoreShield) {
		Creature effector = effect.getEffector();
		Creature effected = effect.getEffected();
		// define values
		ActionModifier modifier = template.getActionModifiers(effect);
		SkillElement element = template.getElement();
		int randomDamageType = template instanceof SkillAttackInstantEffect skillAttackInstantEffect ? skillAttackInstantEffect.getRnddmg() : 0;
		boolean useTemplateDmg = template instanceof NoReduceSpellATKInstantEffect;
		boolean send = !(template instanceof DelayedSpellAttackInstantEffect) && !(template instanceof ProcAtkInstantEffect);
		OneTimeBoostSkillAttack boost = OneTimeBoostSkillAttackEffect.getActiveBoost(effector, template);

		AttackStatus status = switch (element) {
			case NONE -> calculatePhysicalStatus(effector, effected, template, effect);
			default -> effect.isMagicalCritical(template.getPosition()) ? AttackStatus.CRITICAL : AttackStatus.NORMALHIT;
		};

		int baseAttack = 0;
		float bonus = 0;
		HitType ht = HitType.PHHIT;
		List<AttackResult> weaponAttack = new ArrayList<>();
		float damage = 0;
		Set<CalculationType> calculationTypes = EnumSet.of(CalculationType.SKILL);
		if (effector instanceof Player p && p.getEquipment().isDualWeaponEquipped())
			calculationTypes.add(CalculationType.DUAL_WIELD);
		if (!useTemplateDmg) {
			OptionalInt absoluteDamage = element == SkillElement.NONE && effector instanceof Player player
				? player.getGameStats().rollAbsoluteWeaponDamage() : OptionalInt.empty();
			if (absoluteDamage.isPresent()) {
				baseAttack = absoluteDamage.getAsInt();
				if (effect.getSkillType() == SkillType.MAGICAL)
					ht = HitType.MAHIT;
				AttackStatus baseStatus = AttackStatus.getBaseStatus(status);
				if (baseStatus != AttackStatus.DODGE && baseStatus != AttackStatus.RESIST)
					damage = baseAttack;
			} else if (effector instanceof SummonedObject && !(effector instanceof Servant)) {
				ht = effect.getSkillType() == SkillType.MAGICAL ? HitType.MAHIT : HitType.PHHIT;
				baseAttack = effector.getGameStats().getMainHandPAttack(calculationTypes).getBase();
				weaponAttack = StatFunctions.calculateAttackDamage(effect.getEffector(), SkillElement.NONE, status, calculationTypes);
			} else {
				switch (effect.getSkillType()) {
					case MAGICAL:
						ht = HitType.MAHIT;
						baseAttack = effector.getGameStats().getMainHandMAttack(calculationTypes).getBase();
						if (baseAttack == 0 && effector.getAttackType() == ItemAttackType.PHYSICAL) { // dirty fix for staffs and maces -.-
							calculationTypes.add(CalculationType.APPLY_POWER_SHARD_DAMAGE);
							if (element == SkillElement.NONE) { // fix for magical skills which actually inflict physical damage
								weaponAttack = StatFunctions.calculateAttackDamage(effect.getEffector(), SkillElement.NONE, status, calculationTypes);
							}
							calculationTypes.add(CalculationType.REMOVE_POWER_SHARD);
							baseAttack = effector.getGameStats().getMainHandPAttack(calculationTypes).getBase();
						}
						break;
					default:
						if (element == SkillElement.NONE) {
							calculationTypes.add(CalculationType.APPLY_POWER_SHARD_DAMAGE);
							baseAttack = effector.getGameStats().getMainHandPAttack(calculationTypes).getBase();
							calculationTypes.add(CalculationType.REMOVE_POWER_SHARD);
							weaponAttack = StatFunctions.calculateAttackDamage(effect.getEffector(), SkillElement.NONE, status, calculationTypes);
						} else {
							baseAttack = effector.getGameStats().getMainHandMAttack(calculationTypes).getBase();
						}
						break;
				}
			}
		}
		for (AttackResult res : weaponAttack) {
			damage += res.getExactDamage();
		}
		// add skill damage
		switch (template.getMode()) {
			case ADD -> damage += skillDamage;
			case PERCENT -> damage += baseAttack * skillDamage / 100f;
		}

		// add bonus damage
		if (modifier != null) {
			bonus = modifier.analyze(effect);
			switch (modifier.getFunc()) {
				case ADD:
					break;
				case PERCENT:
					bonus = baseAttack * bonus / 100f;
					break;
			}
		}

		boolean isPhysical = element == SkillElement.NONE;
		if (!useTemplateDmg) {
			if (isPhysical) {
				damage += bonus;
			} else {
				boolean applyMagicalSkillBoostBonus = template.shouldApplyMagicalSkillBoostBonus(effect);
				damage = StatFunctions.calculateMagicalSkillDamage(effector, effected, damage, (int) bonus, template, applyMagicalSkillBoostBonus,
					template.shouldUseKnowledge(), template.shouldUseBoostSpellAttackEffects());
			}
			if (template.shouldApplyAttackerMovementModifier()) {
				damage = StatFunctions.adjustStatByMovementModifier(effector, isPhysical ? StatEnum.PHYSICAL_ATTACK : StatEnum.MAGICAL_ATTACK, damage);
			}
		}
		if (boost != null) {
			damage = boost.calculateDamage(damage);
			boost.consumeCharge();
		}

		if (randomDamageType > 0)
			damage = randomizeDamage(randomDamageType, damage);

		if (status.isCritical() && !useTemplateDmg) {
			int critAddDmg = template.calculateCritAddDmg(effect);
			StatEnum stat = element == SkillElement.NONE ? StatEnum.PHYSICAL_CRITICAL_DAMAGE_REDUCE : StatEnum.MAGICAL_CRITICAL_DAMAGE_REDUCE;
			damage = calculateWeaponCritical(element, effector, effected, damage, critAddDmg, stat);
		}

		if (isPhysical) {
			float def = StatFunctions.adjustStatByMovementModifier(effected, StatEnum.PHYSICAL_DEFENSE, effected.getGameStats().getPDef().getCurrent());
			damage -= def / 10;
		}

		switch (AttackStatus.getBaseStatus(status)) {
			case BLOCK -> damage = calculateBlockedDamage(effected, damage);
			case PARRY -> damage *= 0.6f;
		}

		if (effector instanceof Npc) {
			damage = effector.getAi().modifyOwnerDamage(damage, effected, effect);
		}

		if (effect.getSkill() != null && effect.getSkill().getEffectedList().size() > 1 && template.isShared()) {
			damage /= effect.getSkill().getEffectedList().size();
		}
		damage = StatFunctions.adjustDamageByPvpOrPveModifiers(effector, effected, damage, effect.getPvpDamage(), useTemplateDmg, element);

		if (damage < 0)
			damage = 0;

		if (effected instanceof Npc) {
			damage = effected.getAi().modifyDamage(effector, damage, effect);
		}
		calculateEffectResult(effect, effected, (int) damage, status, ht, ignoreShield, template.getPosition(), send);
	}

	private static float randomizeDamage(int randomDamageType, float damage) {
		float multiplier = switch (randomDamageType) {
			case 1 -> {
				int roll = Rnd.get(0, 19);
				yield roll <= 6  ? 0.5f :
					roll <= 12 ? 1.0f :
						1.5f;
			}

			case 2 ->
				Rnd.chance() < 70.0f ? 0.6f : 2.0f;

			case 3 -> {
				int roll = Rnd.get(0, 19);
				yield roll <= 6  ? 0.9f :
					roll <= 12 ? 1.0f :
						1.1f;
			}

			case 6 ->
				Rnd.chance() < 70.0f ? 1.0f : 2.0f;

			case 4, 5, 7, 8, 9, 10 ->
				1.0f;

			default ->
				throw new IllegalArgumentException(
					"Unhandled random damage type rnddmg=\"" + randomDamageType + "\""
				);
		};

		return damage * multiplier;
	}

	private static void calculateEffectResult(Effect effect, Creature effected, int damage, AttackStatus status, HitType hitType, boolean ignoreShield,
		int position, boolean send) {
		AttackResult attackResult = new AttackResult(damage, status, hitType);
		if (!ignoreShield) {
			effected.getObserveController().checkShieldStatus(Collections.singletonList(attackResult), effect, effect.getEffector());
			effect.setReflectedDamage(attackResult.getReflectedDamage());
			effect.setReflectedSkillId(attackResult.getReflectedSkillId());
			attackResult.getShieldDamages().forEach(effect::addShieldDamage);
			effect.setMpAbsorbed(attackResult.getMpAbsorbed());
			effect.setMpShieldSkillId(attackResult.getMpShieldSkillId());
			effect.setProtectedDamage(attackResult.getProtectedDamage());
			effect.setProtectedSkillId(attackResult.getProtectedSkillId());
			effect.setProtectorId(attackResult.getProtectorId());
			effect.setShieldDefense(attackResult.getShieldType());
		}
		effect.setReserveds(new EffectReserved(position, attackResult.getDamage(), ResourceType.HP, true, send, attackResult.getAttackStatus()), false);
		effect.setAttackStatus(attackResult.getAttackStatus());
		effect.setLaunchSubEffect(attackResult.isLaunchSubEffect());
	}

	/**
	 * This method calculates the magical attack status and damage in the following order:<br>
	 * 1. calculate status<br>
	 * 2. calculate main & off hand damage<br>
	 * 3. apply stat modifiers<br>
	 * 4. resolve shields, then add any additional hits<br>
	 * @param attacker Creature attacking
	 * @param attacked Creature being attacked
	 * @param calculationTypes
	 * @return {@code List<AttackResult>} containing the results for each hand
	 */
	public static List<AttackResult> calculateMagAttackResult(Creature attacker, Creature attacked, SkillElement element, Set<CalculationType> calculationTypes) {
		AttackStatus attackStatus = calculateMagicalStatus(attacker, attacked, 100, false);
		List<AttackResult> attackResultList = StatFunctions.calculateAttackDamage(attacker, element, attackStatus, calculationTypes);
		adjustDamageByStatModifiers(attacker, attacked, attackStatus, attackResultList, element);
		finishAutoAttack(attacker, attacked, attackResultList);
		return attackResultList;
	}

	public static int calculateMagicalOverTimeSkillResult(Effect effect, float skillDamage, EffectTemplate template, boolean useMagicBoost) {
		Creature effector = effect.getEffector();
		Creature effected = effect.getEffected();
		float damage;

		if (effector instanceof Trap) {
			damage = skillDamage;
		} else {
			damage = StatFunctions.calculateMagicalSkillDamage(effector, effected, skillDamage, 0, template, useMagicBoost, false, false);

			AttackStatus status = effect.isMagicalCritical(template.getPosition()) ? AttackStatus.CRITICAL : AttackStatus.NORMALHIT;
			if (status == AttackStatus.CRITICAL) {
				int critAddDmg = template.calculateCritAddDmg(effect);
				damage = calculateWeaponCritical(template.getElement(), effector, effected, damage, critAddDmg,
					StatEnum.MAGICAL_CRITICAL_DAMAGE_REDUCE);
			}
			damage = StatFunctions.adjustDamageByPvpOrPveModifiers(effector, effected, damage, effect.getPvpDamage(), false, template.getElement());
		}

		if (damage < 1)
			damage = 1;

		if (effected instanceof Npc)
			damage = effected.getAi().modifyDamage(effector, damage, effect);

		return (int) damage;
	}

	private static AttackStatus calculatePhysicalStatus(Creature attacker, Creature attacked, EffectTemplate template, Effect effect) {
		int accMod = template.getAccMod2() + template.getAccMod1() * effect.getSkillLevel();
		if (!template.isNoResist()) {
			OneTimeBoostSkillAttack boost = OneTimeBoostSkillAttackEffect.getActiveBoost(attacker, template);
			if (boost != null)
				accMod += boost.calculatePhysicalAccuracyBonus(attacker.getGameStats().getMainHandPAccuracy());
		}
		boolean cannotMiss = template instanceof SkillAttackInstantEffect skillAttackInstantEffect && skillAttackInstantEffect.isCannotmiss();
		return calculatePhysicalStatus(attacker, attacked, true, accMod, template.calculateCritProbMod(effect), true, cannotMiss);
	}

	private static AttackStatus calculatePhysicalStatus(Creature attacker, Creature attacked, boolean isMainHand, int accMod, int criticalProb,
		boolean isSkill, boolean cannotMiss) {
		AttackStatus status = AttackStatus.NORMALHIT;

		if (!cannotMiss) {
			if (!isSkill && StatFunctions.checkIsDodgedHit(attacker, attacked, accMod))
				status = AttackStatus.DODGE;
			else if (attacked instanceof Player player && player.getEquipment().isShieldEquipped()
				&& StatFunctions.checkIsBlockedHit(attacker, attacked, accMod))
				status = AttackStatus.BLOCK;
			else if (attacked instanceof Player && StatFunctions.checkIsParriedHit(attacker, attacked, accMod))
				status = AttackStatus.PARRY;
		} else {
			StatFunctions.checkIsDodgedHit(attacker, attacked, accMod);
			StatFunctions.checkIsBlockedHit(attacker, attacked, accMod);
			StatFunctions.checkIsParriedHit(attacker, attacked, accMod);
		}
		if (StatFunctions.checkIsPhysicalCriticalHit(attacker, attacked, isMainHand, criticalProb, isSkill)) {
			status = switch (status) {
				case BLOCK -> AttackStatus.CRITICAL_BLOCK;
				case PARRY -> AttackStatus.CRITICAL_PARRY;
				case DODGE -> AttackStatus.CRITICAL_DODGE;
				default -> AttackStatus.CRITICAL;
			};
		}
		return isMainHand ? status : AttackStatus.getOffHandStats(status);
	}

	/**
	 * Every + 100 delta of (MR - MA) = + 10% to resist<br>
	 * if the difference is 1000 = 100% resist
	 */
	public static AttackStatus calculateMagicalStatus(Creature attacker, Creature attacked, int criticalProb, boolean isSkill) {
		if (!isSkill) {
			if (Rnd.get(1, 1000) <= StatFunctions.calculateMagicalResistRate(attacker, attacked, 0, SkillElement.NONE))
				return AttackStatus.RESIST;
		}

		if (StatFunctions.calculateMagicalCriticalRate(attacker, attacked, criticalProb)) {
			return AttackStatus.CRITICAL;
		}

		return AttackStatus.NORMALHIT;
	}

	private static ItemGroup getWeaponGroup(Creature effector, boolean mainHand) {
		if (effector instanceof Player) {
			Item weapon = mainHand ? ((Player) effector).getEquipment().getMainHandWeapon() : ((Player) effector).getEquipment().getOffHandWeapon();
			if (weapon != null) {
				return weapon.getItemTemplate().getItemGroup();
			}
		} else if (effector instanceof Npc) {
			NpcTemplate temp = DataManager.NPC_DATA.getNpcTemplate(((Npc) effector).getNpcId());
			NpcEquippedGear npcGear = temp.getEquipment();
			if (npcGear != null && npcGear.getItem(mainHand ? ItemSlot.MAIN_HAND : ItemSlot.MAIN_OFF_HAND) != null) {
				return npcGear.getItem(mainHand ? ItemSlot.MAIN_HAND : ItemSlot.MAIN_OFF_HAND).getItemGroup();
			}
		}
		return null;
	}
}
