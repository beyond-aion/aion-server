package com.aionemu.gameserver.controllers.effect;

import java.util.*;
import java.util.concurrent.locks.StampedLock;
import java.util.function.Predicate;

import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.NpcTimer;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.EmotionType;
import com.aionemu.gameserver.model.PlayerClass;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ABNORMAL_EFFECT;
import com.aionemu.gameserver.network.aion.serverpackets.SM_EMOTION;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.services.drop.DropService;
import com.aionemu.gameserver.skillengine.effect.*;
import com.aionemu.gameserver.skillengine.model.*;
import com.aionemu.gameserver.utils.PacketSendUtility;

/**
 * @author ATracer, Wakizashi, Sippolo, Cheatkiller, Neon
 */
public class EffectController {

	/** Pause of an NPC after a movement or combat restriction ended, before it decides again. */
	private static final long RESTRICTION_RECOVERY_MS = 100;

	private final Creature owner;
	private final StampedLock lock = new StampedLock();
	private volatile Map<String, Effect> passiveEffectMap = Collections.emptyMap();
	private final Map<String, Effect> abnormalEffectMap = new LinkedHashMap<>();
	private Set<Effect> noFlySources;
	private volatile int abnormals;
	/** Until this time a delayed knockback of the owner is pending, so another knockback must not start in the meantime. */
	private volatile long forcedMoveLockedUntilMillis;
	/** Delayed effects whose abnormal states start at their hit, with the states they will set. Changed under the write lock. */
	private final Map<Effect, Integer> pendingEffects = new HashMap<>();
	/** Union of the states in {@link #pendingEffects}, read without the lock. */
	private volatile int pendingAbnormals;

	public EffectController(Creature owner) {
		this.owner = owner;
	}

	public Creature getOwner() {
		return owner;
	}

	public void addEffect(Effect nextEffect) {
		Map<String, Effect> mapToUpdate = getMapForEffect(nextEffect);

		boolean useEffectId = true;
		if (nextEffect.isPassive()) {
			Effect existingEffect;
			long stamp = lock.readLock();
			try {
				existingEffect = mapToUpdate.get(nextEffect.getStack());
			} finally {
				lock.unlockRead(stamp);
			}
			if (existingEffect != null && existingEffect.isPassive()) {
				// check stack level
				if (existingEffect.getSkillStackLvl() > nextEffect.getSkillStackLvl())
					return;

				// check skill level (when stack level same)
				if (existingEffect.getSkillStackLvl() == nextEffect.getSkillStackLvl() && existingEffect.getSkillLevel() > nextEffect.getSkillLevel())
					return;

				existingEffect.endEffect();
				useEffectId = false;
			}
		}

		if (useEffectId) {
			// idea here is that effects with same effectId shouldn't stack, effect with higher basic lvl takes priority
			if (searchConflict(mapToUpdate, nextEffect)) {
				if (!nextEffect.isPassive() && nextEffect.getTargetSlot() != SkillTargetSlot.DEBUFF)
					nextEffect.setEffectResult(EffectResult.CONFLICT);
				return;
			}
		}
		endConflictedEffect(mapToUpdate, nextEffect);
		checkEffectCooldownId(nextEffect);

		// max 3 aura effects or 1 toggle skill in noshoweffects
		if (isNoShowToggle(nextEffect)) {
			int mts = nextEffect.getSkillSubType() == SkillSubType.CHANT ? 3 : 1;
			// Rangers & Riders are allowed to use 2 Toggle skills. There might be a pattern.
			if (nextEffect.getEffector() instanceof Player player && (player.getPlayerClass() == PlayerClass.RANGER
				|| player.getPlayerClass() == PlayerClass.RIDER)) {
				mts = 2;
			}
			List<Effect> filteredMap = nextEffect.getSkillSubType() == SkillSubType.CHANT ? getAuraEffects() : getNoShowToggleEffectsExceptAuras();
			if (filteredMap.size() >= mts)
				filteredMap.getFirst().endEffect();
		}

		// max 4 chants
		if (nextEffect.isChant()) {
			List<Effect> chants = filterEffects(abnormalEffectMap, e -> !isNoShowToggle(e) && e.isChant());
			if (chants.size() >= 4)
				chants.getFirst().endEffect();
		}
		put(mapToUpdate, nextEffect);

		nextEffect.startEffect();

		if (!nextEffect.isPassive())
			broadCastEffects(nextEffect);
	}

	protected final void put(Effect nextEffect) {
		put(getMapForEffect(nextEffect), nextEffect);
	}

	private void put(Map<String, Effect> mapToUpdate, Effect nextEffect) {
		long stamp = lock.writeLock();
		try {
			mapToUpdate.put(nextEffect.getStack(), nextEffect);
		} finally {
			lock.unlockWrite(stamp);
		}
	}

	private void endConflictedEffect(Map<String, Effect> effectMap, Effect newEffect) {
		int conflictId = newEffect.getSkillTemplate().getConflictId();
		if (conflictId == 0)
			return;
		Effect effectToEnd = findFirstEffect(effectMap, effect -> effect.getSkillTemplate().getConflictId() == conflictId);
		if (effectToEnd != null)
			effectToEnd.endEffect();
	}

	private boolean searchConflict(Map<String, Effect> mapToUpdate, Effect nextEffect) {
		if (checkExtraEffect(mapToUpdate, nextEffect))
			return false;
		Effect effectToEnd = null;
		long stamp = lock.readLock();
		try {
			mainLoop:
			for (Effect effect : mapToUpdate.values()) {
				if (!canConflict(effect, nextEffect))
					continue;
				for (EffectTemplate et : effect.getEffectTemplates()) {
					if (et.getEffectId() == 0)
						continue;
					for (EffectTemplate et2 : nextEffect.getEffectTemplates()) {
						if (et2.getEffectId() == 0)
							continue;
						if ((et.getEffectId() == et2.getEffectId()) || (et instanceof SilenceEffect && et2 instanceof SilenceEffect)) {
							if (et.getBasicLvl() > et2.getBasicLvl()) {
								return true;
							} else {
								effectToEnd = effect;
								break mainLoop;
							}
						}
					}
				}
			}
		} finally {
			lock.unlockRead(stamp);
		}
		if (effectToEnd != null)
			effectToEnd.endEffect(effectToEnd.getTargetSlot() != nextEffect.getTargetSlot());
		return false;
	}

	/**
	 * @return True if {@code newEffectTemplate} is in conflict with another existing effect.
	 */
	public boolean isConflicting(Effect newEffect) {
		if (newEffect.isPassive() || newEffect.getTargetSlot() == SkillTargetSlot.DEBUFF)
			return false;
		Map<String, Effect> mapForEffect = getMapForEffect(newEffect.getSkillTemplate(), false);
		long stamp = lock.readLock();
		try {
			for (Effect currentEffect : mapForEffect.values()) {
				if (!canConflict(currentEffect, newEffect))
					continue;
				for (EffectTemplate newEffectTemplate : newEffect.getEffectTemplates()) {
					if (newEffectTemplate.getEffectId() == 0)
						continue;
					for (EffectTemplate currentEffectTemplate : currentEffect.getEffectTemplates()) {
						if (currentEffectTemplate.getEffectId() == 0)
							continue;
						if ((currentEffectTemplate.getEffectId() == newEffectTemplate.getEffectId())
							|| (currentEffectTemplate instanceof SilenceEffect && newEffectTemplate instanceof SilenceEffect)) {
							if (currentEffectTemplate.getBasicLvl() > newEffectTemplate.getBasicLvl() && !(currentEffectTemplate instanceof HideEffect)) {
								return true;
							}
						}
					}
				}
			}
		} finally {
			lock.unlockRead(stamp);
		}
		return false;
	}

	private static boolean canConflict(Effect e1, Effect e2) {
		if (e1.getTargetSlot() == e2.getTargetSlot())
			return true;
		if (!Collections.disjoint(e1.getPossibleConflictEffectTypes(), e2.getPossibleConflictEffectTypes()))
			return true; // a few effect types can even conflict on differing target slots (example: Barricade of Steel and Holy Shield)
		return false;
	}

	private boolean checkExtraEffect(Map<String, Effect> effectMap, Effect nextEffect) {
		if (nextEffect.isPassive() || nextEffect.getDispelCategory() != DispelCategoryType.EXTRA)
			return false;
		Effect extraEffect = findFirstEffect(effectMap, effect -> effect.getDispelCategory() == DispelCategoryType.EXTRA
			&& !effect.getSkillTemplate().getStack().startsWith("IDSEAL_BOSS_VRITRA_BUFF"));
		if (extraEffect != null) {
			extraEffect.endEffect();
			return true;
		}
		return false;
	}

	private List<Effect> getAuraEffects() {
		return filterEffects(abnormalEffectMap, effect -> isNoShowToggle(effect) && effect.getSkillSubType() == SkillSubType.CHANT);
	}

	private List<Effect> getNoShowToggleEffectsExceptAuras() {
		return filterEffects(abnormalEffectMap, effect -> isNoShowToggle(effect) && effect.getSkillSubType() != SkillSubType.CHANT);
	}

	private void checkEffectCooldownId(Effect effect) {
		if (effect.isPassive() || effect.getTargetSlot() == SkillTargetSlot.NOSHOW)
			return;
		int cdId = effect.getSkillTemplate().getCooldownId();
		if (cdId == 1)
			return;
		int size = 1;
		switch (cdId) {
			case 273: // Erosion & Flamecage
			case 353: // Lockdown & Dazing Severe Blow
				size = 2;
				break;
			case 6:
				size = 10;
				break;
		}
		List<Effect> effects = filterEffects(abnormalEffectMap,
			e -> !isNoShowToggle(e) && e.getTargetSlot() == effect.getTargetSlot() && e.getSkillTemplate().getCooldownId() == cdId);
		if (effects.size() >= size)
			effects.getFirst().endEffect();
		// archer buffs
		if (cdId >= 2020 && cdId <= 2030) {
			int count = 0;
			Effect toRemove = null;
			for (Effect eff : getAbnormalEffectsToShow()) {
				switch (eff.getSkillTemplate().getCooldownId()) {
					case 2020: // Dodging
					case 2022: // Focused Shots
					case 2024: // Aiming
					case 2026: // Bestial Fury
					case 2028: // Hunter's Eye
					case 2030: // Strong Shots
						if (toRemove == null)
							toRemove = eff;
						if (++count >= 2) {
							toRemove.endEffect();
							return;
						}
						break;
				}
			}
		}
	}

	private Map<String, Effect> getMapForEffect(Effect effect) {
		return getMapForEffect(effect.getSkillTemplate(), true);
	}

	private Map<String, Effect> getMapForEffect(SkillTemplate template, boolean initialize) {
		return template.isPassive() ? getPassiveEffectMap(initialize) : abnormalEffectMap;
	}

	private Map<String, Effect> getPassiveEffectMap(boolean initialize) {
		if (initialize && passiveEffectMap == Collections.EMPTY_MAP) {
			synchronized (this) {
				if (passiveEffectMap == Collections.EMPTY_MAP)
					passiveEffectMap = new LinkedHashMap<>();
			}
		}
		return passiveEffectMap;
	}

	public Effect getAbnormalEffect(String stack) {
		long stamp = lock.readLock();
		try {
			return abnormalEffectMap.get(stack);
		} finally {
			lock.unlockRead(stamp);
		}
	}

	public boolean hasAbnormalEffect(Predicate<Effect> predicate) {
		return findFirstEffect(abnormalEffectMap, predicate) != null;
	}

	public boolean hasAbnormalEffect(int skillId) {
		return hasAbnormalEffect(effect -> effect.getSkillId() == skillId);
	}

	public boolean isUnderNormalShield() {
		return hasAbnormalEffect(e -> (e.getShieldDefense() & ShieldType.NORMAL.getId()) == ShieldType.NORMAL.getId());
	}

	public void broadCastEffects(Effect effect) {
		int slot = effect != null ? effect.getTargetSlot().getId() : SkillTargetSlot.FULLSLOTS;
		List<Effect> effects = getAbnormalEffects();
		PacketSendUtility.broadcastPacket(getOwner(), new SM_ABNORMAL_EFFECT(getOwner(), abnormals, effects, slot));
	}

	/**
	 * Also clears the client's generic NOFLY icon, which belongs to the debuff row even when the effect is on a summon.
	 */
	public void refreshAbnormalStatus() {
		broadCastEffects(null);
	}

	public void clearEffect(Effect effect, boolean broadCastEffects) {
		Map<String, Effect> effectMap = getMapForEffect(effect.getSkillTemplate(), false);
		long stamp = lock.writeLock();
		try {
			Effect oldEffect = effectMap.get(effect.getStack());
			if (oldEffect != null) {
				if (!oldEffect.equals(effect))
					return; // effect in map was already replaced by a newer one (e.g. when toggling many auras), so there's no need to re-broadcast
				effectMap.remove(effect.getStack());
			}
		} finally {
			lock.unlockWrite(stamp);
		}
		if (broadCastEffects)
			broadCastEffects(effect);
	}

	public Effect findBySkillId(int skillId) {
		SkillTemplate skillTemplate = DataManager.SKILL_DATA.getSkillTemplate(skillId);
		if (skillTemplate == null)
			throw new NullPointerException("Skill with ID " + skillId + " does not exist");
		return findFirstEffect(getMapForEffect(skillTemplate, false), effect -> effect.getSkillId() == skillId);
	}

	public void removeEffect(int skillId) {
		Effect effect = findBySkillId(skillId);
		if (effect != null)
			effect.endEffect();
	}

	public void removeHideEffects() {
		removeEffects(abnormalEffectMap, Effect::isHideEffect);
	}

	public void removePetOrderUnSummonEffects() {
		removeEffects(abnormalEffectMap, Effect::isPetOrderUnSummonEffect);
	}

	public void removeParalyzeEffects() {
		removeEffects(abnormalEffectMap, Effect::isParalyzeEffect);
	}

	public void removeStunEffects() {
		removeEffects(abnormalEffectMap, Effect::isStunEffect);
	}

	/**
	 * Removes Transform effects from owner. For more info see {@link TransformEffect} it doesn't remove Avatar transforms (TODO find out on retail)
	 */
	public void removeTransformEffects() {
		removeEffects(abnormalEffectMap, effect -> {
			for (EffectTemplate et : effect.getEffectTemplates()) {
				if (et instanceof TransformEffect && ((TransformEffect) et).getTransformType() != TransformType.AVATAR)
					return true;
			}
			return false;
		});
	}

	public void removeInstanceEffects() {
		removeEffects(abnormalEffectMap, effect -> {
			if (effect.getDispelCategory() == DispelCategoryType.NPC_BUFF)
				return true;
			for (EffectTemplate et : effect.getEffectTemplates()) {
				if (et instanceof TransformEffect te && te.getTransformType() == TransformType.FORM1)
					return true;
			}
			return false;
		});
	}

	private void removeEffects(Map<String, Effect> mapForEffect, Predicate<Effect> predicate) {
		for (Effect effect : filterEffects(mapForEffect, predicate))
			effect.endEffect();
	}

	private Effect findFirstEffect(Map<String, Effect> effectMap, Predicate<Effect> filter) {
		long stamp = lock.readLock();
		try {
			for (Effect effect : effectMap.values()) {
				if (filter.test(effect))
					return effect;
			}
		} finally {
			lock.unlockRead(stamp);
		}
		return null;
	}

	public List<Effect> getAllEffects() {
		long stamp = lock.readLock();
		try {
			List<Effect> effects = new ArrayList<>(abnormalEffectMap.values());
			effects.addAll(passiveEffectMap.values());
			return effects;
		} finally {
			lock.unlockRead(stamp);
		}
	}

	private List<Effect> filterEffects(Map<String, Effect> effectMap, Predicate<Effect> filter) {
		List<Effect> effects = new ArrayList<>();
		long stamp = lock.readLock();
		try {
			for (Effect effect : effectMap.values()) {
				if (filter.test(effect))
					effects.add(effect);
			}
		} finally {
			lock.unlockRead(stamp);
		}
		return effects;
	}

	/**
	 * Removes all effects by given dispel slot type
	 */
	public void removeByDispelSlotType(DispelSlotType dispelSlotType) {
		removeByDispelEffect(null, dispelSlotType, 255, 100, 100);
	}

	public boolean removeByEffectId(int effectId, int dispelLevel, int power) {
		return removeByEffectId(abnormalEffectMap, effectId, dispelLevel, power);
	}

	private boolean removeByEffectId(Map<String, Effect> effectMap, int effectId, int dispelLevel, int power) {
		Effect effectToEnd = findFirstEffect(effectMap,
			effect -> effect.getReqDispelLevel() <= dispelLevel && effect.containsEffectId(effectId) && removePower(effect, power));
		if (effectToEnd != null) {
			effectToEnd.endEffect();
			return true;
		} else {
			return false;
		}
	}

	public void removeByDispelEffect(EffectType effectType, DispelSlotType dispelSlotType, int count, int dispelLevel, int power) {
		removeByDispelEffect(abnormalEffectMap, effectType, dispelSlotType, count, dispelLevel, power);
	}

	private int removeByDispelEffect(Map<String, Effect> effectMap, EffectType effectType, DispelSlotType dispelSlotType, int count, int dispelLevel,
		int power) {
		List<Effect> effectsToEnd = new ArrayList<>();
		long stamp = lock.readLock();
		try {
			for (Effect effect : effectMap.values()) {
				// check count
				if (count == 0)
					break;
				if (effectType != null) {
					if (!effect.getSkillTemplate().hasAnyEffect(effectType))
						continue;
					if (effectType.equals(EffectType.STUN) && effect.getSkillId() == 11904) { // avatar skill irremovable by Remove Shock TODO: logic
						continue;
					}
				}
				if (dispelSlotType != null) {
					if (effect.getTargetSlot() != SkillTargetSlot.of(dispelSlotType))
						continue;
				}
				// check dispel level
				if (effect.getReqDispelLevel() > dispelLevel)
					continue;

				if (removePower(effect, power))
					effectsToEnd.add(effect);
				// decrease count
				count--;
			}
		} finally {
			lock.unlockRead(stamp);
		}
		for (Effect effect : effectsToEnd)
			effect.endEffect();
		return count;
	}

	/**
	 * Calculates effects that will be removed and reduces their power. Used only in DispelBuffCounterAtkEffect
	 * 
	 * @return number of effects that will be removed
	 */
	public int calculateBuffsOrEffectorDebuffsToRemove(Effect effect, int count, int dispelLevel, int power) {
		int dispelledEffectCount = 0;
		long stamp = lock.readLock();
		try {
			for (Effect ef : abnormalEffectMap.values()) {
				if (count == 0)
					break;
				if (!isDispellable(ef))
					continue;
				DispelCategoryType dispelCat = ef.getDispelCategory();
				SkillTargetSlot targetSlot = ef.getSkillTemplate().getTargetSlot();

				if (targetSlot != SkillTargetSlot.BUFF && targetSlot != SkillTargetSlot.DEBUFF && dispelCat != DispelCategoryType.ALL)
					continue;

				// remove only debuffs of the effector
				if (targetSlot == SkillTargetSlot.DEBUFF && !effect.getEffector().equals(ef.getEffector()))
					continue;

				switch (dispelCat) {
					case ALL:
					case BUFF:// DispelBuffCounterAtkEffect
						if (ef.getReqDispelLevel() <= dispelLevel && removePower(ef, power)) {
							ef.setDesignatedDispelEffect(effect);
							dispelledEffectCount++;
							count--;
						}
						break;
				}
			}
		} finally {
			lock.unlockRead(stamp);
		}
		return dispelledEffectCount;
	}

	public void removeEffectByDispelCat(DispelCategoryType dispelCat, SkillTargetSlot targetSlot, int count, int dispelLevel, int power) {
		List<Effect> effectsToEnd = new ArrayList<>();
		boolean insufficientDispelPower = false;
		boolean insufficientDispelLevel = false;
		long stamp = lock.readLock();
		try {
			for (Effect effect : abnormalEffectMap.values()) {
				if (count == 0)
					break;
				if (!isDispellable(effect))
					continue;
				if (effect.getTargetSlot() != targetSlot)
					continue;

				boolean remove = false;
				switch (dispelCat) {
					case ALL:// DispelDebuffEffect
						if ((effect.getDispelCategory() == DispelCategoryType.ALL || effect.getDispelCategory() == DispelCategoryType.DEBUFF_MENTAL
							|| effect.getDispelCategory() == DispelCategoryType.DEBUFF_PHYSICAL) && effect.getReqDispelLevel() <= dispelLevel)
							remove = true;
						break;
					case DEBUFF_MENTAL:// DispelDebuffMentalEffect
						if ((effect.getDispelCategory() == DispelCategoryType.ALL || effect.getDispelCategory() == DispelCategoryType.DEBUFF_MENTAL)
							&& effect.getReqDispelLevel() <= dispelLevel)
							remove = true;
						break;
					case DEBUFF_PHYSICAL:// DispelDebuffPhysicalEffect
						if ((effect.getDispelCategory() == DispelCategoryType.ALL || effect.getDispelCategory() == DispelCategoryType.DEBUFF_PHYSICAL)
							&& effect.getReqDispelLevel() <= dispelLevel)
							remove = true;
						break;
					case BUFF:// DispelBuffEffect or DispelBuffCounterAtkEffect
						if (effect.getDispelCategory() == DispelCategoryType.BUFF && effect.getReqDispelLevel() <= dispelLevel)
							remove = true;
						break;
					case STUN:
						if (effect.getDispelCategory() == DispelCategoryType.STUN)
							remove = true;
						break;
					case NPC_BUFF:// DispelNpcBuff
						if (effect.getDispelCategory() == DispelCategoryType.NPC_BUFF)
							remove = true;
						break;
					case NPC_DEBUFF_PHYSICAL:// DispelNpcDebuff
						if (effect.getDispelCategory() == DispelCategoryType.NPC_DEBUFF_PHYSICAL)
							remove = true;
						break;
				}

				if (remove) {
					if (removePower(effect, power)) {
						effectsToEnd.add(effect);
						count--;
					} else if (owner instanceof Player) {
						insufficientDispelPower = true;
					}
				} else
					insufficientDispelLevel = true;
			}
		} finally {
			lock.unlockRead(stamp);
		}
		for (Effect effect : effectsToEnd) // end outside lock so broadcasting effects can't cause deadlocks
			effect.endEffect();
		if (owner instanceof Player) {
			if (insufficientDispelPower)
				PacketSendUtility.sendPacket((Player) owner, SM_SYSTEM_MESSAGE.STR_MSG_NOT_ENOUGH_DISPELCOUNT());
			if (insufficientDispelLevel)
				PacketSendUtility.sendPacket((Player) owner, SM_SYSTEM_MESSAGE.STR_MSG_NOT_ENOUGH_DISPELLEVEL());
		}
	}

	private boolean isNoShowToggle(Effect effect) {
		return effect.getTargetSlot() == SkillTargetSlot.NOSHOW && effect.isToggle();
	}

	private boolean isDispellable(Effect effect) {
		if (isNoShowToggle(effect))
			return false;
		if (effect.isSanctuaryEffect())
			return false;
		// skip effects that are about to be removed by another dispel effect
		if (effect.getDesignatedDispelEffect() != null)
			return false;
		// effects with duration 86400000 cant be dispelled
		// TODO recheck
		if (effect.getDuration() >= 86400000 && !isRemovableEffect(effect))
			return false;
		return true;
	}

	public void dispelBuffCounterAtkEffect(Effect effect) {
		List<Effect> effectsToEnd = filterEffects(abnormalEffectMap, e -> effect.equals(e.getDesignatedDispelEffect()));
		for (Effect ef : effectsToEnd) {
			ef.endEffect();
		}
	}

	// TODO this should be removed
	private boolean isRemovableEffect(Effect effect) {
		int skillId = effect.getSkillId();
		switch (skillId) {
			case 20941:
			case 20942:
			case 19370:
			case 19371:
			case 19372:
			case 20530:
			case 20531:
			case 19345:
			case 19346:
			case 21438:
			case 21121:
			case 21124:
				// TODO
				return true;
			default:
				return false;
		}
	}

	private boolean removePower(Effect effect, int power) {
		return effect.removePower(power) <= 0;
	}

	/**
	 * Removes all effects from controllers and ends them appropriately Passive effect will not be removed
	 */
	public void removeAllEffects() {
		removeAllEffects(false);
	}

	public void removeAllEffects(boolean logout) {
		List<Effect> effects;
		if (logout) { // remove all effects on logout
			effects = getAllEffects();
		} else {
			effects = filterEffects(abnormalEffectMap, this::canRemoveOnDie);
		}
		for (Effect effect : effects) // end outside lock so broadcasting effects can't cause deadlocks
			effect.endEffect(false);
		if (!logout)
			broadCastEffects(null);
	}

	protected boolean canRemoveOnDie(Effect effect) {
		return effect.canRemoveOnDie();
	}

	public boolean isUnderFear() {
		return isAbnormalSet(AbnormalState.FEAR);
	}

	public boolean isConfused() {
		return isAbnormalSet(AbnormalState.CONFUSE);
	}

	/**
	 * @return copy of abnormals list
	 */
	public List<Effect> getAbnormalEffects() {
		return filterEffects(abnormalEffectMap, e -> !isNoShowToggle(e));
	}

	/**
	 * @return list of effects to display as top icons
	 */
	public List<Effect> getAbnormalEffectsToTargetSlot(final int slot) {
		return filterEffects(abnormalEffectMap, e -> !isNoShowToggle(e) && e.getTargetSlot().getId() == slot);
	}

	/**
	 * @return list of effects to display as top icons
	 */
	public List<Effect> getAbnormalEffectsToShow() {
		return filterEffects(abnormalEffectMap, e -> e.getTargetSlot() != SkillTargetSlot.NOSHOW);
	}

	public void setAbnormal(AbnormalState state) {
		owner.getObserveController().notifyAbnormalSettedObservers(state);
		long stamp = lock.writeLock();
		try {
			abnormals |= state.getId();
		} finally {
			lock.unlockWrite(stamp);
		}
		notifyNpcMovementRestrictionChanged(state);

		// TODO move to observer?
		if (owner instanceof Player player) {
			// if player is sitting when setting certain abnormal states, he is forcefully made to stand up. The looting, chair and dead states share the
			// resting bit without being a rest, and unsetting it there would leave him in a state neither he nor his client can make sense of
			boolean isResting = player.isInState(CreatureState.RESTING) && !player.isInState(CreatureState.FLYING)
				&& !player.isInState(CreatureState.FLOATING_CORPSE);
			if (isResting && isInAnyAbnormalState(AbnormalState.AUTOMATICALLY_STANDUP)) {
				player.unsetState(CreatureState.RESTING);
				PacketSendUtility.broadcastPacket(player, new SM_EMOTION(player, EmotionType.STAND), true);
			}
			if ((state.getId() & AbnormalState.CANT_GLIDE.getId()) != 0)
				player.getFlyController().stopGlidingByServer();
			// the states which interrupt an item use leave him no control over himself, so the rest of what he was busy with ends as well
			if ((state.getId() & AbnormalState.CANCEL_ITEM_USE.getId()) != 0) {
				if (player.isProtectionActive())
					player.getController().stopProtectionActiveTask();
				var interactionTask = player.getInteractionTask();
				if (interactionTask != null)
					interactionTask.abort();
				if (player.isLooting())
					DropService.getInstance().closeDropList(player, player.getLootingNpcOid());
			}
		}
	}

	public void unsetAbnormal(AbnormalState state) {
		boolean changed;
		long stamp = lock.writeLock();
		try {
			int count = 0;
			for (Effect effect : abnormalEffectMap.values())
				if ((effect.getAbnormals() & state.getId()) == state.getId() && ++count == 2)
					return;
			int previous = abnormals;
			abnormals &= ~state.getId();
			changed = previous != abnormals;
		} finally {
			lock.unlockWrite(stamp);
		}
		if (changed)
			notifyNpcRestrictionReleased(state);
	}

	private void notifyNpcMovementRestrictionChanged(AbnormalState state) {
		if ((state.getId() & AbnormalState.CANT_MOVE_STATE.getId()) != 0 && owner instanceof Npc npc)
			npc.getMoveController().onMovementRestrictionChanged();
	}

	/**
	 * The end of a movement or combat restriction of an NPC. The NPC re-evaluates its movement and its combat decision only after
	 * {@link #RESTRICTION_RECOVERY_MS}, through the {@link NpcTimer#RESTRICTION_RECOVERY} timer. The flags are already released here, so the restarted
	 * combat decision sees them cleared. A start of a restriction is not delayed, see {@link #setAbnormal}.
	 */
	private void notifyNpcRestrictionReleased(AbnormalState state) {
		if (!(owner instanceof Npc npc))
			return;
		boolean movement = (state.getId() & AbnormalState.CANT_MOVE_STATE.getId()) != 0;
		if (!movement && (state.getId() & npc.getCantAttackState().getId()) == 0)
			return;
		// The combat decision is restarted in any case: one that came due in the pause was held back. A dead or despawned NPC is safe here: its timers are
		// cancelled at death and despawn, and the movement and combat re-evaluations check the life state themselves.
		npc.getWorkQueue().schedule(NpcTimer.RESTRICTION_RECOVERY, System.currentTimeMillis() + RESTRICTION_RECOVERY_MS, () -> {
			if (movement)
				npc.getMoveController().onMovementRestrictionChanged();
			if (npc.getAi() instanceof NpcAI npcAi)
				npcAi.onCantAttackStateReleased();
		});
	}

	/**
	 * NOFLY can come from the owner or its summon. Count both here since the effect lists are updated separately.
	 */
	public void addNoFlySource(Effect source) {
		long stamp = lock.writeLock();
		try {
			if (noFlySources == null)
				noFlySources = new HashSet<>();
			if (!noFlySources.add(source))
				return;
			abnormals |= AbnormalState.NOFLY.getId();
		} finally {
			lock.unlockWrite(stamp);
		}
		owner.getObserveController().notifyAbnormalSettedObservers(AbnormalState.NOFLY);
	}

	public boolean removeNoFlySource(Effect source) {
		long stamp = lock.writeLock();
		try {
			if (noFlySources == null || !noFlySources.remove(source))
				return false;
			if (noFlySources.isEmpty()) {
				noFlySources = null;
				abnormals &= ~AbnormalState.NOFLY.getId();
			}
			return true;
		} finally {
			lock.unlockWrite(stamp);
		}
	}

	/**
	 * Blocks new knockbacks until the given time, as a delayed knockback starts at its hit time
	 */
	public void lockForcedMove(long untilMillis) {
		forcedMoveLockedUntilMillis = Math.max(forcedMoveLockedUntilMillis, untilMillis);
	}

	public boolean isForcedMoveLocked() {
		return System.currentTimeMillis() < forcedMoveLockedUntilMillis;
	}

	/**
	 * Registers an effect whose abnormal states start at its hit, so they count as pending until it is removed. Ignores an empty state mask.
	 */
	public void addPendingEffect(Effect effect, int states) {
		if (states == 0)
			return;
		long stamp = lock.writeLock();
		try {
			pendingEffects.put(effect, states);
			pendingAbnormals = unionOfPendingEffects();
		} finally {
			lock.unlockWrite(stamp);
		}
	}

	/**
	 * Removes a delayed effect, whether its states were set or it ended or was dropped before. An NPC whose last pending CANT_ATTACK_STATE went without a
	 * set state requests a new combat decision, so a held decision is not lost.
	 */
	public void removePendingEffect(Effect effect) {
		int removedStates;
		long stamp = lock.writeLock();
		try {
			Integer states = pendingEffects.remove(effect);
			if (states == null)
				return;
			removedStates = states;
			pendingAbnormals = unionOfPendingEffects();
		} finally {
			lock.unlockWrite(stamp);
		}
		if (owner instanceof Npc npc && npc.getAi() instanceof NpcAI npcAi && (removedStates & npc.getCantAttackState().getId()) != 0
			&& !isInAnyAbnormalStateOrPending(npc.getCantAttackState()))
			npcAi.onCantAttackStateReleased();
	}

	/** Must be called under the write lock. */
	private int unionOfPendingEffects() {
		int union = 0;
		for (int states : pendingEffects.values())
			union |= states;
		return union;
	}

	/**
	 * @return the abnormal states of delayed effects which are not set yet, as a bit mask of {@link AbnormalState} ids
	 */
	public int getPendingAbnormals() {
		return pendingAbnormals;
	}

	/**
	 * Used for checking unique abnormal states, which counts the states of delayed effects that are pending as set
	 */
	public boolean isAbnormalSetOrPending(AbnormalState state) {
		if (state == AbnormalState.NONE)
			return abnormals == 0 && pendingAbnormals == 0;
		return ((abnormals | pendingAbnormals) & state.getId()) == state.getId();
	}

	/**
	 * Used for compound abnormal state checks, which counts the states of delayed effects that are pending as set
	 */
	public boolean isInAnyAbnormalStateOrPending(AbnormalState state) {
		if (state == AbnormalState.NONE)
			return abnormals == 0 && pendingAbnormals == 0;
		return ((abnormals | pendingAbnormals) & state.getId()) != 0;
	}

	/**
	 * Used for checking unique abnormal states
	 */
	public boolean isAbnormalSet(AbnormalState state) {
		if (state == AbnormalState.NONE)
			return abnormals == 0;
		return (abnormals & state.getId()) == state.getId();
	}

	/**
	 * Used for compound abnormal state checks
	 */
	public boolean isInAnyAbnormalState(AbnormalState state) {
		if (state == AbnormalState.NONE)
			return abnormals == 0;
		return (abnormals & state.getId()) != 0;
	}

	public int getAbnormals() {
		return abnormals;
	}

	public boolean isEmpty() {
		return abnormalEffectMap.isEmpty();
	}

	public void resetDesignatedDispelEffect(Effect effect) {
		long stamp = lock.readLock();
		try {
			for (Effect ef : abnormalEffectMap.values()) {
				if (effect.equals(ef.getDesignatedDispelEffect())) {
					ef.resetDesignatedDispelEffect();
				}
			}
		} finally {
			lock.unlockRead(stamp);
		}
	}
}
