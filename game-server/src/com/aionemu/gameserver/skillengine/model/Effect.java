package com.aionemu.gameserver.skillengine.model;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.configs.main.CustomConfig;
import com.aionemu.gameserver.controllers.attack.AggroList;
import com.aionemu.gameserver.controllers.attack.AttackStatus;
import com.aionemu.gameserver.controllers.attack.ShieldDamage;
import com.aionemu.gameserver.controllers.effect.CumulativeResistType;
import com.aionemu.gameserver.controllers.observer.ActionObserver;
import com.aionemu.gameserver.controllers.observer.AttackCalcObserver;
import com.aionemu.gameserver.controllers.observer.ObserverType;
import com.aionemu.gameserver.model.SkillElement;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.stats.calc.StatOwner;
import com.aionemu.gameserver.model.templates.item.ItemTemplate;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ATTACK_STATUS.TYPE;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SKILL_ACTIVATION;
import com.aionemu.gameserver.services.event.Event;
import com.aionemu.gameserver.skillengine.SkillEngine;
import com.aionemu.gameserver.skillengine.effect.*;
import com.aionemu.gameserver.skillengine.model.EffectReserved.ResourceType;
import com.aionemu.gameserver.skillengine.periodicaction.PeriodicAction;
import com.aionemu.gameserver.skillengine.periodicaction.PeriodicActions;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.utils.stats.StatFunctions;

/**
 * @author ATracer, Wakizashi, Sippolo, kecimis, Neon
 */
public class Effect implements StatOwner {

	private final Creature effector;
	private final Creature effected;
	private final SkillTemplate skillTemplate;
	private Skill skill;
	private int skillLevel;
	private Integer duration;
	private long endTime;
	private SubEffectType subEffectType = SubEffectType.NONE;
	private Future<?> endTask = null;
	private Future<?>[] periodicTasks = null;
	private Future<?> periodicActionsTask = null;

	private int effectedHp = -1;

	private final Set<EffectReserved> reservedEffects = new HashSet<>();

	private SpellStatus spellStatus = SpellStatus.NONE;
	private DashStatus dashStatus = DashStatus.NONE;
	private AttackStatus attackStatus = AttackStatus.NORMALHIT;
	private final boolean[] magicalCriticals = new boolean[4];
	private boolean magicalCriticalRolled;
	private boolean magicalCritical;

	/**
	 * shield effects related
	 */
	private int shieldDefense;
	private int reflectedDamage = 0;
	private int reflectedSkillId = 0;
	/**
	 * Creatures this effect has latched as doomed (see {@link com.aionemu.gameserver.model.stats.container.CreatureLifeStats#latchLethalHit}), released once the effect is applied.
	 */
	private List<Creature> lethalHitLatches;
	/**
	 * Damage redirected by the effected's shields (reflected to the attacker or taken over by a protector), calculated with this effect and dealt
	 * when this effect hits.
	 */
	private List<ShieldDamage> shieldDamages;
	private boolean applied;
	private int protectedSkillId = 0;
	private int protectedDamage = 0;
	private int protectorId = 0;
	private int mpAbsorbed = 0;
	private int mpShieldSkillId = 0;

	private boolean addedToController;
	/** Delay from the application of this effect until its abnormal states start. */
	private int stateDelayMillis;
	private boolean stateScheduled;
	/** True if the forced move of a knockback of this effect was already sent, so it is not sent again at the hit. */
	private boolean forcedMoveHandled;
	/** Type byte of the forced move packet, 16 for skill effects, the low 4 bits of the attack number for auto attack procs. */
	private int forcedMoveType = 16;
	private final List<Runnable> observerRemoveTasks = new ArrayList<>();
	private boolean launchSubEffect = true;
	private Effect subEffect;

	private AtomicBoolean hasEnded = new AtomicBoolean();
	private boolean isCancelOnDmg;
	private boolean subEffectAbortedBySubConditions;

	/**
	 * Hate that will be placed on effected list
	 */
	private int tauntHate;
	/**
	 * Total hate that will be broadcasted
	 */
	private int effectHate;

	private final Map<Integer, EffectTemplate> successEffects = new ConcurrentHashMap<>();

	private int carvedSignet = 0;

	private int signetBurstedCount = 0;

	private int abnormals;

	private float targetX, targetY, targetZ;
	private float x, y, z;
	private int worldId, instanceId;

	private ForceType forceType;

	/**
	 * power of effect ( used for dispels)
	 */
	private int power;

	private EffectResult effectResult = EffectResult.NORMAL;

	private boolean endedByTime = false;

	private Effect designatedDispelEffect = null;

	// Whether this effect is a sub effect of another effect
	private boolean isSubEffect = false;
	private boolean applyCriticalProcEffect = false;
	private final AtomicBoolean allowGodstoneActivation = new AtomicBoolean();

	public Effect(Skill skill, Creature effected) {
		this(skill.getEffector(), effected, skill.getSkillTemplate(), skill.getSkillLevel(), null, null);
		this.skill = skill;
		ActivationAttribute activationAttribute = skillTemplate.getActivationAttribute();
		if (activationAttribute == ActivationAttribute.ACTIVE || activationAttribute == ActivationAttribute.CHARGE)
			this.allowGodstoneActivation.set(true);
	}

	public Effect(Creature effector, Creature effected, SkillTemplate skillTemplate, int skillLevel) {
		this(effector, effected, skillTemplate, skillLevel, null, null);
	}

	/**
	 * If duration is null, it will be calculated upon execution, else the forced value will be used.
	 */
	public Effect(Creature effector, Creature effected, SkillTemplate skillTemplate, int skillLevel, Integer duration, ForceType forceType) {
		this(effector, effected, skillTemplate, skillLevel, duration, forceType, false, null);
	}

	public Effect(Creature effector, Creature effected, SkillTemplate skillTemplate, int skillLevel, Integer duration, ForceType forceType, boolean isSubEffect, Set<Integer> magicalCriticalPositions) {
		this.effector = effector;
		this.effected = effected;
		this.skillTemplate = skillTemplate;
		this.skillLevel = skillLevel;
		this.duration = duration;
		this.forceType = forceType;
		this.isSubEffect = isSubEffect;
		this.power = skillTemplate.getReqDispelCount();
		if (magicalCriticalPositions != null)
			setMagicalCriticals(magicalCriticalPositions);
	}

	public void setWorldPosition(int worldId, int instanceId, float x, float y, float z) {
		this.x = x;
		this.y = y;
		this.z = z;
		this.worldId = worldId;
		this.instanceId = instanceId;
	}

	public int getEffectorId() {
		return effector.getObjectId();
	}

	public final Skill getSkill() {
		return skill;
	}

	public void setAbnormal(AbnormalState state) {
		abnormals |= state.getId();
	}

	public int getAbnormals() {
		return abnormals;
	}

	public int getSkillId() {
		return skillTemplate.getSkillId();
	}

	public String getSkillName() {
		return skillTemplate.getName();
	}

	public final SkillTemplate getSkillTemplate() {
		return skillTemplate;
	}

	public SkillSubType getSkillSubType() {
		return skillTemplate.getSubType();
	}

	public String getStack() {
		return skillTemplate.getStack();
	}

	public int getSkillLevel() {
		return skillLevel;
	}

	public int getSkillStackLvl() {
		return skillTemplate.getLvl();
	}

	public SkillType getSkillType() {
		return skillTemplate.getType();
	}

	public int getDuration() {
		return duration == null ? 0 : duration;
	}

	/**
	 * @return The effected from effect constructor, can differ from getEffected if effect got reflected via shield observer.
	 */
	public Creature getOriginalEffected() {
		return effected;
	}

	/**
	 * @return The creature which receives the damage/skill results. It will be the effector if {@link #isReflected()} returns true.
	 */
	public Creature getEffected() {
		return isReflected() ? effector : effected;
	}

	public Creature getEffector() {
		return effector;
	}

	public boolean isPassive() {
		return skillTemplate.isPassive();
	}

	public boolean isPeriodic() {
		return periodicTasks != null;
	}

	public void setPeriodicTask(Future<?> periodicTask, int position) {
		if (periodicTasks == null)
			periodicTasks = new Future<?>[4];
		else if (periodicTasks[position - 1] != null && periodicTask != null) {
			periodicTask.cancel(false);
			throw new IllegalStateException(getClass().getSimpleName() + " already has a periodic task at position " + position);
		}
		this.periodicTasks[position - 1] = periodicTask;
	}

	public AttackStatus getAttackStatus() {
		return attackStatus;
	}

	public void setAttackStatus(AttackStatus attackStatus) {
		this.attackStatus = attackStatus;
	}

	public boolean isMagicalCritical(int position) {
		return magicalCriticals[position - 1];
	}

	/**
	 * Rolls the magical critical for the given effect position, or takes over the one an earlier position already rolled, since a cast only rolls once
	 * per target.
	 */
	public void rollMagicalCritical(int position, int criticalProb) {
		if (!magicalCriticalRolled) {
			magicalCritical = StatFunctions.calculateMagicalCriticalRate(effector, effected, criticalProb);
			magicalCriticalRolled = true;
		}
		reuseMagicalCritical(position);
	}

	/**
	 * Takes over the magical critical of an earlier effect position without rolling one.
	 */
	public void reuseMagicalCritical(int position) {
		magicalCriticals[position - 1] = magicalCritical;
	}

	/**
	 * An effect which got filtered out breaks the chain, so the next effect position rolls its own magical critical again.
	 */
	public void resetMagicalCritical() {
		magicalCritical = false;
		magicalCriticalRolled = false;
	}

	private void setMagicalCriticals(Set<Integer> positions) {
		magicalCritical = false;
		magicalCriticalRolled = true;
		for (int i = 0; i < magicalCriticals.length; i++) {
			int position = i + 1;
			magicalCriticals[i] = positions.contains(position);
			magicalCritical |= magicalCriticals[i];
		}
	}

	public List<EffectTemplate> getEffectTemplates() {
		return skillTemplate.getEffects().getEffects();
	}

	public boolean isToggle() {
		return skillTemplate.getActivationAttribute() == ActivationAttribute.TOGGLE;
	}

	public boolean isChant() {
		return skillTemplate.getTargetSlot() == SkillTargetSlot.CHANT;
	}

	public SkillTargetSlot getTargetSlot() {
		return skillTemplate.getTargetSlot();
	}

	public int getTargetSlotLevel() {
		return skillTemplate.getTargetSlotLevel();
	}

	public DispelCategoryType getDispelCategory() {
		return skillTemplate.getDispelCategory();
	}

	public int getReqDispelLevel() {
		return skillTemplate.getReqDispelLevel();
	}

	public int getEffectedHp() {
		return effectedHp;
	}

	public EffectReserved getReserveds(int position) {
		synchronized (reservedEffects) {
			for (EffectReserved er : reservedEffects) {
				if (er.getPosition() == position)
					return er;
			}
		}
		return new EffectReserved(0, 0, ResourceType.HP, true, false);
	}

	public void setReserveds(EffectReserved er, boolean overTimeEffect) {
		// set effected hp
		// TODO RI_ChargeAttack_G, RI_ChargingFlight_G
		boolean instantSkill = false;
		if (this.getSkill() != null && this.getSkill().isInstantSkill())
			instantSkill = true;
		if (er.getType() == ResourceType.HP && er.getValue() != 0 && !overTimeEffect && !instantSkill && !getEffected().isInvulnerable()) {
			Creature effected = getEffected();
			int value = (er.isDamage() ? -er.getValue() : er.getValue());
			value += effected.getLifeStats().getCurrentHp();
			if (value <= 0) {
				value = 0;
				if (er.isDamage())
					latchLethalHit(effected, er.getValue());
				effectedHp = 0;
			} else {
				effectedHp = Math.max(1, (int) (100f * value / effected.getLifeStats().getMaxHp()));
			}
		}
		synchronized (reservedEffects) {
			reservedEffects.add(er);
		}
	}

	/**
	 * Marks the effected as doomed until this effect hits, if the given damage will kill it.
	 */
	private void latchLethalHit(Creature effected, int damage) {
		synchronized (reservedEffects) {
			if (lethalHitLatches != null && lethalHitLatches.contains(effected))
				return;
			if (effected.getLifeStats().latchLethalHit(effector, damage)) {
				if (lethalHitLatches == null)
					lethalHitLatches = new ArrayList<>(1);
				lethalHitLatches.add(effected);
			}
		}
	}

	private void releaseLethalHitLatches() {
		List<Creature> latches;
		synchronized (reservedEffects) {
			latches = lethalHitLatches;
			lethalHitLatches = null;
		}
		if (latches != null)
			latches.forEach(creature -> creature.getLifeStats().releaseLethalHit());
	}

	public void addShieldDamage(ShieldDamage shieldDamage) {
		synchronized (reservedEffects) {
			if (shieldDamages == null)
				shieldDamages = new ArrayList<>(1);
			shieldDamages.add(shieldDamage);
		}
	}

	/**
	 * Deals the pending shield damage which must be dealt before the hit, or all of it.
	 */
	private void applyShieldDamages(boolean beforeHitOnly) {
		List<ShieldDamage> toApply = new ArrayList<>();
		synchronized (reservedEffects) {
			if (shieldDamages == null)
				return;
			for (Iterator<ShieldDamage> iter = shieldDamages.iterator(); iter.hasNext();) {
				ShieldDamage shieldDamage = iter.next();
				if (!beforeHitOnly || shieldDamage.beforeHit()) {
					toApply.add(shieldDamage);
					iter.remove();
				}
			}
		}
		toApply.forEach(ShieldDamage::apply);
	}

	public Set<EffectReserved> getReservedEffectsToSend() {
		Set<EffectReserved> toSend = new TreeSet<>();
		synchronized (reservedEffects) {
			for (EffectReserved er : reservedEffects) {
				if (!er.isSend() || er.getValue() == 0)
					continue;
				// A later resist can remove an earlier FP or MP attack from the successful effects.
				if (er.isDamage() && (er.getType() == ResourceType.FP || er.getType() == ResourceType.MP) && !isInSuccessEffects(er.getPosition()))
					continue;
				toSend.add(er);
			}
		}
		if (toSend.isEmpty()) // effects without a sent value (like damage over time) can still show their attack status
			return Collections.singleton(new EffectReserved(0, 0, ResourceType.HP, true, true, attackStatus));
		return toSend;
	}

	public boolean isLaunchSubEffect() {
		return launchSubEffect;
	}

	public void setLaunchSubEffect(boolean launchSubEffect) {
		this.launchSubEffect = launchSubEffect;
	}

	public int getShieldDefense() {
		return shieldDefense;
	}

	public void setShieldDefense(int shieldDefense) {
		if ((shieldDefense & ShieldType.SKILL_REFLECTOR.getId()) != 0 && getSkillSubType() != SkillSubType.ATTACK && getSkillSubType() != SkillSubType.DEBUFF)
			shieldDefense &= ~ShieldType.SKILL_REFLECTOR.getId(); // disable SKILL_REFLECTOR bit (only attack type effects can reflect whole effects)
		this.shieldDefense = shieldDefense;
	}

	/**
	 * @return True if the whole effect is reflected (through shield observer)
	 */
	public boolean isReflected() {
		return (shieldDefense & ShieldType.SKILL_REFLECTOR.getId()) != 0;
	}

	public int getReflectedDamage() {
		return this.reflectedDamage;
	}

	public void setReflectedDamage(int value) {
		this.reflectedDamage = value;
	}

	public int getReflectedSkillId() {
		return this.reflectedSkillId;
	}

	public void setReflectedSkillId(int value) {
		this.reflectedSkillId = value;
	}

	public int getProtectedSkillId() {
		return this.protectedSkillId;
	}

	public void setProtectedSkillId(int skillId) {
		this.protectedSkillId = skillId;
	}

	public int getProtectedDamage() {
		return this.protectedDamage;
	}

	public void setProtectedDamage(int protectedDamage) {
		this.protectedDamage = protectedDamage;
	}

	public int getProtectorId() {
		return this.protectorId;
	}

	public void setProtectorId(int protectorId) {
		this.protectorId = protectorId;
	}

	public SpellStatus getSpellStatus() {
		return spellStatus;
	}

	public void setSpellStatus(SpellStatus spellStatus) {
		this.spellStatus = spellStatus;
	}

	public DashStatus getDashStatus() {
		return dashStatus;
	}

	public void setDashStatus(DashStatus dashStatus) {
		this.dashStatus = dashStatus;
	}

	/**
	 * Number of signets carved on target
	 */
	public int getCarvedSignet() {
		return this.carvedSignet;
	}

	public void setCarvedSignet(int value) {
		this.carvedSignet = value;
	}

	public Effect getSubEffect() {
		return subEffect;
	}

	public void setSubEffect(Effect subEffect) {
		this.subEffect = subEffect;
	}

	public boolean containsEffectId(int effectId) {
		for (EffectTemplate template : successEffects.values()) {
			if (template.getEffectId() == effectId)
				return true;
		}
		return false;
	}

	public void setForceType(ForceType forceType) {
		this.forceType = forceType;
	}

	public ForceType getForceType() {
		return forceType;
	}

	public boolean isForcedEffect() {
		return forceType != null;
	}

	public boolean isPhysicalEffect() {
		EffectTemplate mainEffectTemplate = skillTemplate.getEffectTemplate(1);
		return mainEffectTemplate != null && mainEffectTemplate.getElement() == SkillElement.NONE;
	}

	/**
	 * Do initialization with proper calculations<br>
	 * Correct lifecycle of Effect: INITIALIZE - APPLY - START - END
	 */
	public void initialize() {
		if (skillTemplate.getEffects() == null)
			return;

		if (effected != null && effected.getEffectController().isConflicting(this))
			setEffectResult(EffectResult.CONFLICT);
		if (effectResult != EffectResult.CONFLICT) {
			for (EffectTemplate template : getEffectTemplates()) {
				template.calculate(this);
			}
		}
		if (!isInSuccessEffects(1)) {
			successEffects.clear();
		} else {
			effectHate = calculateHateForSuccessEffects();
			if (isLaunchSubEffect()) {
				for (EffectTemplate template : successEffects.values()) {
					template.calculateSubEffect(this);
				}
			}
			if (effector instanceof Player p && getAttackStatus() == AttackStatus.CRITICAL && getSubEffect() == null && !isPeriodic() && Rnd.chance() < 10) {
				Effect criticalProcEffect = SkillEngine.getInstance().createCriticalProcEffect(p, getEffected(), skillTemplate.getSkillId());
				if (criticalProcEffect != null && criticalProcEffect.getEffectResult() != EffectResult.DODGE && criticalProcEffect.getEffectResult() != EffectResult.RESIST) {
					applyCriticalProcEffect = true;
					setSpellStatus(criticalProcEffect.getSpellStatus());
					setSubEffect(criticalProcEffect);
					setSubEffectType(criticalProcEffect.getSubEffectType());
					setTargetLoc(criticalProcEffect.getTargetX(), criticalProcEffect.getTargetY(), criticalProcEffect.getTargetZ());
				}
			}
		}

		if (successEffects.isEmpty()) {
			if (effectResult == EffectResult.CONFLICT) {
				setAttackStatus(AttackStatus.DODGE);
			} else if (isPhysicalEffect()) {
				if (getAttackStatus() == AttackStatus.CRITICAL)
					setAttackStatus(AttackStatus.CRITICAL_DODGE);
				else
					setAttackStatus(AttackStatus.DODGE);
				setSpellStatus(SpellStatus.DODGE2);
				effectResult = EffectResult.DODGE;
			} else {
				if (getAttackStatus() == AttackStatus.CRITICAL)
					setAttackStatus(AttackStatus.CRITICAL_RESIST);// TODO recheck
				else
					setAttackStatus(AttackStatus.RESIST);
				setSpellStatus(SpellStatus.NONE);
				effectResult = EffectResult.RESIST;
			}
		}

		// set spellstatus for sm_castspell_end packet
		switch (AttackStatus.getBaseStatus(getAttackStatus())) {
			case DODGE:
				if (effectResult != EffectResult.CONFLICT)
					setSpellStatus(SpellStatus.DODGE);
				break;
			case PARRY:
				if (getSpellStatus() == SpellStatus.NONE)
					setSpellStatus(SpellStatus.PARRY);
				break;
			case BLOCK:
				if (getSpellStatus() == SpellStatus.NONE)
					setSpellStatus(SpellStatus.BLOCK);
				break;
			case RESIST:
				setSpellStatus(SpellStatus.RESIST);
				break;
		}
	}

	private int calculateHateForSuccessEffects() {
		if (skillTemplate.getHostileType() == HostileType.NONE)
			return 0;

		int effectHate = 0;
		for (EffectTemplate template : successEffects.values()) {
			effectHate += template.calculateHate(this);
		}
		return effectHate == 0 ? 0 : StatFunctions.calculateHate(getEffector(), effectHate);
	}

	/**
	 * Apply all effect templates
	 */
	public void applyEffect() {
		Creature effected = getEffected();
		if (effected == null || effected.getAi() == null) {
			applyEffectNow();
			return;
		}
		// the NPC reacts to the whole effect, damage and sub effects, not to the part applied so far
		effected.getAi().applyThenReact(this::applyEffectNow);
	}

	private void applyEffectNow() {
		synchronized (reservedEffects) {
			applied = true;
		}
		try {
			applyShieldDamages(true); // reflected damage hits the attacker before the hit itself lands
			applyEffect0();
		} finally {
			try {
				applyShieldDamages(false); // protected damage, and shield damage calculated while applying (damage which is calculated at hit time)
			} finally {
				releaseLethalHitLatches();
				if (subEffect != null)
					subEffect.discardIfNotApplied();
			}
		}
	}

	/**
	 * Drops the latches and the shield damage of a sub effect which was calculated with its parent effect but not launched, since it will never
	 * hit.
	 */
	private void discardIfNotApplied() {
		List<ShieldDamage> dropped;
		synchronized (reservedEffects) {
			if (applied)
				return;
			applied = true;
			dropped = shieldDamages;
			shieldDamages = null;
		}
		if (dropped != null)
			dropped.forEach(ShieldDamage::discard);
		releaseLethalHitLatches();
		if (subEffect != null)
			subEffect.discardIfNotApplied();
	}

	private void applyEffect0() {
		if (successEffects.isEmpty()) {
			broadcastHate();
			return;
		}

		Creature effected = getEffected();
		try {
			// a target killed by an earlier effect skips the following ones, except those which still apply to a dead target (drains)
			for (EffectTemplate template : successEffects.values()) {
				if (!shouldApplyFurtherEffects(effected, template))
					continue;
				template.applyEffect(this);
				if (shouldApplyFurtherEffects(effected))
					template.startSubEffect(this);
			}
			if (applyCriticalProcEffect && subEffect != null)
				subEffect.applyEffect();
			if (effected != null)
				effected.getAi().onEffectApplied(this);
			if (!addedToController)
				broadcastHateOnApply();
		} catch (Exception e) {
			throw new RuntimeException("Error applying effect of skill " + getSkillId() + " from " + effector + " to " + effected, e);
		}
	}

	private void broadcastHateOnApply() {
		// When the first effect delays the hit, CreatureController.onAttack broadcasts the entire skill's hate at impact.
		if (!(effectInPos(1) instanceof DelayedSpellAttackInstantEffect))
			broadcastHate();
	}

	public void broadcastHate() {
		Creature effected = getEffected();
		if (effected == null || effectHate == 0 || tauntHate < 0) // don't add hate if taunt hate is < 0!
			return;
		if (skillTemplate.getHostileType() == HostileType.INDIRECT) {
			effected.getKnownList().forEachObject(visibleObject -> {
				if (visibleObject instanceof Creature creature) {
					AggroList al = creature.getAggroList();
					if (al.isHating(effector) || al.isHating(effected))
						al.addHate(effector, effectHate);
				}
			});
		} else {
			effected.getAggroList().addHate(effector, effectHate);
		}
		effectHate = 0; // set to 0 to avoid external second broadcast
	}

	private boolean shouldApplyFurtherEffects(Creature effected) {
		return shouldApplyFurtherEffects(effected, null);
	}

	private boolean shouldApplyFurtherEffects(Creature effected, EffectTemplate template) {
		if (effected != null) {
			if (!effected.isSpawned() && !skillTemplate.isPassive()) // only allow on despawned if it's a passive skill (players get them during enterWorld)
				return false;
			if (effected.isDead() && !skillTemplate.hasResurrectEffect() && (template == null || !template.appliesWhenEffectedIsDead()))
				return false;
		}
		return true;
	}

	/**
	 * Start effect which includes: - start effect defined in template - start subeffect if possible - activate toggle skill if needed - schedule end of
	 * effect
	 */
	public void startEffect() {
		synchronized (this) {
			if (hasEnded.get()) // multiple concurrent skill casts can end each others effects by conflict
				return;
			if (successEffects.isEmpty())
				return;

			if (duration == null) {
				if (isToggle()) {
					if (effector instanceof Player)
						activateToggleSkill();
					duration = skillTemplate.getToggleTimer();
				} else {
					duration = calculateEffectsDuration();
				}
			}

			schedulePeriodicActions();

			if (!successEffects.isEmpty()) {
				for (EffectTemplate template : successEffects.values())
					template.startEffect(this);
				addCancelOnDmgObserver();
				// a slow can come with another effect of the skill than the abnormal state, so the speed is only looked at once all of them started
				if (abnormals != 0 && effected instanceof Player player)
					player.getFlyController().stopGlidingIfTooSlow();
			}

			broadcastHateOnApply();

			if (duration == 0)
				return;
			endTime = System.currentTimeMillis() + duration;

			endTask = ThreadPoolManager.getInstance().schedule(() -> {
				endedByTime = true;
				endEffect(true);
			}, duration);
		}
		effected.getPosition().getWorldMapInstance().getInstanceHandler().onStartEffect(this);
	}

	/**
	 * Will visually activate toggle skill
	 */
	private void activateToggleSkill() {
		PacketSendUtility.sendPacket((Player) effector, new SM_SKILL_ACTIVATION(getSkillId(), true));
	}

	/**
	 * Will visually deactivate toggle skill
	 */
	private void deactivateToggleSkill() {
		PacketSendUtility.sendPacket((Player) effector, new SM_SKILL_ACTIVATION(getSkillId(), false));
	}

	public void endEffect() {
		endEffect(true);
	}

	/**
	 * End effect and all effect actions
	 */
	public void endEffect(boolean broadcast) {
		synchronized (this) { // wait for startEffect before ending
			if (!hasEnded.compareAndSet(false, true))
				return;
		}
		stopTasks();
		removeObservers();
		// an effect that ends before its delayed states are set does not set them any more
		Creature pendingTarget = getEffected();
		if (pendingTarget != null)
			pendingTarget.getEffectController().removePendingEffect(this);

		endEffects();

		// if effect is a stance, remove stance from player
		if (effector instanceof Player player) {
			if (player.getController().getStanceSkillId() == getSkillId())
				player.getController().stopStance();
		}

		Creature effected = getEffected();
		// TODO better way to finish
		if (getSkillTemplate().getTargetSlot() == SkillTargetSlot.SPEC2) {
			effected.getLifeStats().increaseHp(TYPE.REGULAR, (int) (effected.getLifeStats().getMaxHp() * 0.2f), getEffector());
			effected.getLifeStats().increaseMp((int) (effected.getLifeStats().getMaxMp() * 0.2f));
		}

		if (isToggle() && effector instanceof Player) {
			deactivateToggleSkill();
		}
		effected.getEffectController().clearEffect(this, broadcast);

		effected.getAi().onEffectEnd(this);
		effected.getPosition().getWorldMapInstance().getInstanceHandler().onEndEffect(this);
	}

	/** True once one end path has claimed this effect, before its abnormal flags are released. */
	public boolean isEnding() {
		return hasEnded.get();
	}

	/**
	 * Stop all scheduled tasks
	 */
	public void stopTasks() {
		if (endTask != null) {
			endTask.cancel(false);
			endTask = null;
		}

		if (periodicTasks != null) {
			for (Future<?> periodicTask : periodicTasks) {
				if (periodicTask != null)
					periodicTask.cancel(false);
			}
			periodicTasks = null;
		}

		stopPeriodicActions();
	}

	/**
	 * @return Time in milliseconds till the effect ends
	 */
	public long getRemainingTimeMillis() {
		return endTime - System.currentTimeMillis();
	}

	public int getRemainingTimeToDisplay() {
		if (getDuration() == 0) // permanent effect (or not yet started, should not happen)
			return -1;
		if (duration >= 86400000 && effected instanceof Npc) // >= 24h
			return -1;
		long remainingTimeMillis = getRemainingTimeMillis();
		return remainingTimeMillis > Integer.MAX_VALUE ? -1 : (int) remainingTimeMillis;
	}

	public boolean canSaveOnLogout() {
		if (skillTemplate.isNoSaveOnLogout())
			return false;
		if (getDuration() == 0) // permanent effect, such as toggle or passive skill (or not yet started, should not happen)
			return false;
		if (duration >= 86400000) // effects with duration >= 24h are event or instance related
			return false;
		return true;
	}

	public long getEndTime() {
		return endTime;
	}

	public int getPvpDamage() {
		return skillTemplate.getPvpDamage();
	}

	public ItemTemplate getItemTemplate() {
		return skill == null ? null : skill.getItemTemplate();
	}

	/**
	 * Try to add this effect to effected controller. With a state delay, the effect is added once that delay has passed.
	 */
	public void addToEffectedController() {
		if (addedToController)
			return;
		if (stateDelayMillis > 0) {
			if (!stateScheduled) {
				stateScheduled = true;
				Creature effected = getEffected();
				// registered before the timer starts, so the states count as pending from now on, see EffectController#addPendingEffect
				if (effected != null)
					effected.getEffectController().addPendingEffect(this, pendingAbnormals());
				ThreadPoolManager.getInstance().schedule(this::addAfterStateDelay, stateDelayMillis);
			}
			return;
		}
		addToEffectedControllerNow();
	}

	private void addAfterStateDelay() {
		Creature effected = getEffected();
		if (effected == null)
			return;
		try {
			// an effect that ended meanwhile must not set its states, they would never be released
			if (effected.isSpawned() && !isEnding()) {
				addToEffectedControllerNow();
				// the AI learns of the state only now, when its abnormal flags are set; a delayed effect that ended meanwhile is not announced
				if (addedToController && !isEnding() && effected.getAi() != null)
					effected.getAi().onEffectStateSet(this);
			}
		} finally {
			// removed after the flags are set, so the states are never missing from both the flags and the pending ones; a state that was not set
			// releases the NPC's held combat decision
			effected.getEffectController().removePendingEffect(this);
		}
	}

	/** The union of the abnormal states that the templates of this effect set when they start. */
	private int pendingAbnormals() {
		int states = 0;
		for (EffectTemplate template : successEffects.values())
			states |= template.getAbnormalState().getId();
		return states;
	}

	/** True if the abnormal states of this effect start after a delay, see {@link #addToEffectedController}. */
	public boolean hasStateDelay() {
		return stateDelayMillis > 0;
	}

	private void addToEffectedControllerNow() {
		if (!addedToController) {
			Creature effected = getEffected();
			if (effected.getLifeStats() != null && !effected.isDead()) {
				effected.getEffectController().addEffect(this);
				addedToController = true;
			}
		}
	}

	public void setStateDelayMillis(int stateDelayMillis) {
		this.stateDelayMillis = stateDelayMillis;
	}

	public void setForcedMoveHandled(boolean forcedMoveHandled) {
		this.forcedMoveHandled = forcedMoveHandled;
	}

	public boolean isForcedMoveHandled() {
		return forcedMoveHandled;
	}

	public void setForcedMoveType(int forcedMoveType) {
		this.forcedMoveType = forcedMoveType;
	}

	public int getForcedMoveType() {
		return forcedMoveType;
	}

	/**
	 * Calculates the duration now, so that the effect can be started before its hit with the same duration. Toggles are not changed.
	 */
	public void fixDuration() {
		if (duration == null && !isToggle())
			duration = calculateEffectsDuration();
	}

	public int getEffectHate() {
		return effectHate;
	}

	public int getTauntHate() {
		return tauntHate;
	}

	public void setTauntHate(int tauntHate) {
		this.tauntHate = tauntHate;
	}

	public void addObserver(Creature target, ActionObserver observer) {
		target.getObserveController().addObserver(observer);
		observerRemoveTasks.add(() -> target.getObserveController().removeObserver(observer));
	}

	public void addObserver(Creature target, AttackCalcObserver observer) {
		target.getObserveController().addAttackCalcObserver(observer);
		observerRemoveTasks.add(() -> target.getObserveController().removeAttackCalcObserver(observer));
	}

	private void removeObservers() {
		observerRemoveTasks.forEach(Runnable::run);
		observerRemoveTasks.clear();
	}

	public void addSuccessEffect(EffectTemplate effect) {
		successEffects.put(effect.getPosition(), effect);
	}

	public boolean isInSuccessEffects(int position) {
		return successEffects.get(position) != null;
	}

	public EffectTemplate effectInPos(int pos) {
		return successEffects.get(pos);
	}

	public Collection<EffectTemplate> getSuccessEffects() {
		return successEffects.values();
	}

	public void addAllEffectToSucess() {
		successEffects.clear();
		for (EffectTemplate template : getEffectTemplates()) {
			successEffects.put(template.getPosition(), template);
		}
	}

	private void schedulePeriodicActions() {
		if (skillTemplate.getPeriodicActions() == null)
			return;
		PeriodicActions periodicActions = skillTemplate.getPeriodicActions();
		if (periodicActions.getPeriodicActions() == null || periodicActions.getPeriodicActions().isEmpty())
			return;
		int checktime = periodicActions.getChecktime();
		periodicActionsTask = ThreadPoolManager.getInstance().scheduleAtFixedRate(() -> {
			for (PeriodicAction action : periodicActions.getPeriodicActions())
				action.act(Effect.this);
		}, checktime, checktime);
	}

	private void stopPeriodicActions() {
		if (periodicActionsTask != null) {
			periodicActionsTask.cancel(false);
			periodicActionsTask = null;
		}
	}

	private int calculateEffectsDuration() {
		EffectTemplate durationTemplate = null;
		long duration = 0;
		// the first effect with a duration > 0 sets the skill duration, longer durations of other effects are ignored (see 620 Armor of Attrition)
		for (EffectTemplate et : successEffects.values()) {
			long templateDuration = et.getDuration2() + ((long) et.getDuration1()) * getSkillLevel(); // some event skills would produce an int overflow
			if (templateDuration > 0) {
				durationTemplate = et;
				duration = et.getRandomTime() > 0 ? templateDuration - Rnd.get(0, et.getRandomTime()) : templateDuration;
				break;
			}
		}

		if (getEffected() instanceof Player effectedPlayer) {
			boolean isEffectorPlayer = (CustomConfig.COUNT_SUMMON_EFFECTS_FOR_CUMULATIVE_RESIST ? effector.getMaster() : effector) instanceof Player;
			if (isEffectorPlayer) {
				duration = applyCumulativeResistDurationMultiplier(duration, effectedPlayer);
			}
			if (skillTemplate.getPvpDuration() != 0 && !effector.equals(effected)) {
				duration = duration * skillTemplate.getPvpDuration() / 100;
			}
		}
		if (durationTemplate instanceof AbstractOverTimeEffect overTimeEffect)
			duration = overTimeEffect.roundDurationToTicks(duration);
		return (int) Math.min(Integer.MAX_VALUE, duration);
	}

	private long applyCumulativeResistDurationMultiplier(long duration, Player effected) {
		for (EffectTemplate et : successEffects.values()) {
			CumulativeResistType cumulativeResistType = switch (et) {
				case FearEffect _ -> CumulativeResistType.FEAR;
				case ParalyzeEffect _ -> CumulativeResistType.PARALYZE;
				case SleepEffect _ -> CumulativeResistType.SLEEP;
				default -> null;
			};
			if (cumulativeResistType != null && !et.isNoResist())
				return effected.getEffectController().calculateAndApplyCumulativeResistDuration(cumulativeResistType, duration);
		}
		return duration;
	}

	public boolean isDeityAvatar() {
		return skillTemplate.isDeityAvatar();
	}

	public float getX() {
		return x;
	}

	public float getY() {
		return y;
	}

	public float getZ() {
		return z;
	}

	public int getWorldId() {
		return worldId;
	}

	public int getInstanceId() {
		return instanceId;
	}

	public SubEffectType getSubEffectType() {
		return subEffectType;
	}

	/**
	 * Client expects one byte(8bits) determining which effect positions (and sub effect type) were successful: <br>
	 *     If effect is dodged -> 0000 0000 <br>
	 *     If effect is resisted -> 0000 0001 <br>
	 *     If e1 is successful -> 0001 0000 <br>
	 *         If e1 is successful and has openaerial as a sub effect -> 0001 0100 <br>
	 *     If e1 and e4 are successful -> 1001 0000 <br><br>
	 *     This byte is used to output the corresponding chat messages.
	 * @return an integer containing all successful effect positions and a subeffect (if one exists)
	 */
	@SuppressWarnings("lossy-conversions")
	public byte getSuccessfulEffectsAsByte() {
		if (effectResult == EffectResult.DODGE)
			return 0;
		if (effectResult == EffectResult.RESIST)
			return 1;
		byte sucEffects = 0;
		for (EffectTemplate effectTemplate : getSuccessEffects()) {
			// e1 = 1000, e2 = 11000, e3 = 111000, e4 = 1111000
			sucEffects += 1 << (effectTemplate.getPosition() + 3);
		}
		sucEffects += subEffectType.getId();
		return sucEffects;
	}

	public void setSubEffectType(SubEffectType subEffectType) {
		this.subEffectType = subEffectType;
	}

	public float getTargetX() {
		return targetX;
	}

	public float getTargetY() {
		return targetY;
	}

	public float getTargetZ() {
		return targetZ;
	}

	public void setTargetLoc(float x, float y, float z) {
		this.targetX = x;
		this.targetY = y;
		this.targetZ = z;
	}

	public void setSubEffectAborted(boolean value) {
		this.subEffectAbortedBySubConditions = value;
	}

	public boolean isSubEffectAbortedBySubConditions() {
		return this.subEffectAbortedBySubConditions;
	}

	private void addCancelOnDmgObserver() {
		if (isCancelOnDmg()) {
			Creature effected = getEffected();
			addObserver(effected, new ActionObserver(ObserverType.ATTACKED) {

				@Override
				public void attacked(Creature creature, int skillId) {
					endEffect();
				}
			});
			addObserver(effected, new ActionObserver(ObserverType.DOT_ATTACKED) {

				@Override
				public void dotattacked(Creature creature, Effect dotEffect) {
					endEffect();
				}
			});
		}
	}

	public void setCancelOnDmg(boolean value) {
		this.isCancelOnDmg = value;
	}

	public boolean isCancelOnDmg() {
		return isCancelOnDmg;
	}

	public void endEffects() {
		boolean hasStatModifiers = false;
		for (EffectTemplate template : successEffects.values()) {
			template.endEffect(this);
			if (!hasStatModifiers && (template.getChange() != null && !template.getChange().isEmpty() || template instanceof AbstractAbsoluteStatEffect))
				hasStatModifiers = true;
		}
		if (hasStatModifiers)
			getEffected().getGameStats().endEffect(this);
	}

	public int getPower() {
		return power;
	}

	public void setPower(int power) {
		this.power = power;
	}

	public int removePower(int power) {
		this.power -= power;

		return this.power;
	}

	public boolean isHideEffect() {
		return getSkillTemplate().hasAnyEffect(EffectType.HIDE);
	}

	public boolean isParalyzeEffect() {
		return getSkillTemplate().hasAnyEffect(EffectType.PARALYZE);
	}

	public boolean isStunEffect() {
		return getSkillTemplate().hasAnyEffect(EffectType.STUN);
	}

	public boolean isSanctuaryEffect() {
		return getSkillTemplate().hasAnyEffect(EffectType.SANCTUARY);
	}

	public boolean isDamageEffect() {
		return getSkillTemplate().hasAnyEffect(EffectType.BACKDASH, EffectType.CARVESIGNET, EffectType.DASH, EffectType.DEATHBLOW,
			EffectType.DELAYEDSPELLATTACKINSTANT, EffectType.DISPELBUFFCOUNTERATK, EffectType.MOVEBEHIND, EffectType.NOREDUCESPELLATKINSTANT,
			EffectType.PROCATKINSTANT, EffectType.SIGNETBURST, EffectType.SKILLATKDRAININSTANT, EffectType.SKILLATTACKINSTANT,
			EffectType.SPELLATKDRAININSTANT, EffectType.SPELLATTACKINSTANT);
	}

	public boolean isNoDeathPenalty() {
		return getSkillTemplate().hasAnyEffect(EffectType.NODEATHPENALTY);
	}

	public boolean isNoResurrectPenalty() {
		return getSkillTemplate().hasAnyEffect(EffectType.NORESURRECTPENALTY);
	}

	public boolean isHiPass() {
		return getSkillTemplate().hasAnyEffect(EffectType.HIPASS);
	}

	public boolean isDelayedDamage() {
		return getSkillTemplate().hasAnyEffect(EffectType.DELAYEDSPELLATTACKINSTANT);
	}

	public boolean isSummoning() {
		return getSkillTemplate().hasAnyEffect(EffectType.SUMMON, EffectType.SUMMONBINDINGGROUPGATE, EffectType.SUMMONFUNCTIONALNPC,
			EffectType.SUMMONGROUPGATE, EffectType.SUMMONHOMING, EffectType.SUMMONHOUSEGATE, EffectType.SUMMONSERVANT, EffectType.SUMMONSKILLAREA,
			EffectType.SUMMONTOTEM, EffectType.SUMMONTRAP);
	}

	public boolean isPetOrderUnSummonEffect() {
		return getSkillTemplate().hasAnyEffect(EffectType.PETORDERUNSUMMON);
	}

	public boolean canRemoveOnDie() {
		if (getSkillTemplate().isNoRemoveOnDie())
			return false;
		if (Event.isEventEffectForceType(forceType))
			return false;
		if (getSkillTemplate().hasAnyEffect(EffectType.XPBOOST))
			return false;
		return true;
	}

	public int getSignetBurstedCount() {
		return signetBurstedCount;
	}

	public void setSignetBurstedCount(int signetBurstedCount) {
		this.signetBurstedCount = signetBurstedCount;
	}

	public final EffectResult getEffectResult() {
		return effectResult;
	}

	public final void setEffectResult(EffectResult effectResult) {
		this.effectResult = effectResult;
	}

	public boolean hasEnded() {
		return hasEnded.get();
	}

	public boolean isEndedByTime() {
		return endedByTime;
	}

	public int getMpAbsorbed() {
		return mpAbsorbed;
	}

	public void setMpAbsorbed(int mpAbsorbed) {
		this.mpAbsorbed = mpAbsorbed;
	}

	public int getMpShieldSkillId() {
		return mpShieldSkillId;
	}

	public void setMpShieldSkillId(int mpShieldSkillId) {
		this.mpShieldSkillId = mpShieldSkillId;
	}

	public Set<EffectType> getPossibleConflictEffectTypes() {
		return skillTemplate.getEffects() == null ? Collections.emptySet() : skillTemplate.getEffects().getPossibleConflictEffectTypes();
	}

	public static class ForceType {

		private static final Map<String, ForceType> forceTypes = new ConcurrentHashMap<>();
		public static final ForceType DEFAULT = getInstance("");
		public static final ForceType MATERIAL_SKILL = getInstance("MATERIAL_SKILL");
		private final String name;

		private ForceType(String name) {
			this.name = name;
		}

		public String getName() {
			return name;
		}

		public static ForceType getInstance(String name) {
			return forceTypes.computeIfAbsent(name, key -> new ForceType(name));
		}
	}

	public Effect getDesignatedDispelEffect() {
		return designatedDispelEffect;
	}

	public boolean setDesignatedDispelEffect(Effect effect) {
		if (designatedDispelEffect == null) {
			designatedDispelEffect = effect;
			return true;
		}
		return false;
	}

	public void resetDesignatedDispelEffect() {
		designatedDispelEffect = null;
	}

	public boolean isSubEffect() {
		return isSubEffect;
	}

	public boolean tryActivateGodstone() {
		return allowGodstoneActivation.compareAndSet(true, false);
	}
}
