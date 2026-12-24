package com.aionemu.gameserver.controllers;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.ai.AISubState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.controllers.attack.AttackRateBalance;
import com.aionemu.gameserver.controllers.attack.AttackResult;
import com.aionemu.gameserver.controllers.attack.AttackStatus;
import com.aionemu.gameserver.controllers.attack.AttackUtil;
import com.aionemu.gameserver.controllers.attack.ShieldDamage;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.EmotionType;
import com.aionemu.gameserver.model.TaskId;
import com.aionemu.gameserver.model.animations.AttackAnimation;
import com.aionemu.gameserver.model.animations.AttackTypeAnimation;
import com.aionemu.gameserver.model.animations.ObjectDeleteAnimation;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Item;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.model.items.GodStone;
import com.aionemu.gameserver.model.stats.container.StatEnum;
import com.aionemu.gameserver.model.templates.item.GodstoneInfo;
import com.aionemu.gameserver.model.templates.item.ItemAttackType;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ATTACK;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ATTACK_STATUS.LOG;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ATTACK_STATUS.TYPE;
import com.aionemu.gameserver.network.aion.serverpackets.SM_EMOTION;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SKILL_CANCEL;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.services.item.ItemPacketService;
import com.aionemu.gameserver.skillengine.SkillEngine;
import com.aionemu.gameserver.skillengine.condition.SkillChargeCondition;
import com.aionemu.gameserver.skillengine.model.*;
import com.aionemu.gameserver.skillengine.model.Skill.SkillMethod;
import com.aionemu.gameserver.skillengine.properties.Properties.CastState;
import com.aionemu.gameserver.taskmanager.tasks.MovementNotifyTask;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.utils.audit.AuditLogger;
import com.aionemu.gameserver.utils.audit.MotionAudit;
import com.aionemu.gameserver.utils.stats.CalculationType;
import com.aionemu.gameserver.world.geo.MaterialSkillUsage;
import com.aionemu.gameserver.world.geo.SurfaceMaterialService;
import com.aionemu.gameserver.world.zone.ZoneInstance;
import com.aionemu.gameserver.world.zone.ZoneUpdateService;

/**
 * This class is for controlling Creatures [npc's, players etc]
 * 
 * @author -Nemesiss-, ATracer(2009-09-29), Sarynth, Wakizashi
 */
public abstract class CreatureController<T extends Creature> extends VisibleObjectController<T> {

	private static final Logger log = LoggerFactory.getLogger(CreatureController.class);
	private MaterialSkillUsage materialSkillUsage;
	private final ConcurrentHashMap<TaskId, Future<?>> tasks = new ConcurrentHashMap<>();

	@Override
	public void notSee(VisibleObject object, ObjectDeleteAnimation animation) {
		super.notSee(object, animation);
		if (object.equals(getOwner().getTarget()) && getOwner().getAi().getSubState() != AISubState.TARGET_LOST)
			getOwner().setTarget(null);
	}

	@Override
	public void notKnow(VisibleObject object) {
		super.notKnow(object);
		if (object instanceof Creature creature)
			getOwner().getAggroList().remove(creature);
	}

	/**
	 * Removes owner from the visualObjects lists of all known objects who can't see him anymore.
	 */
	public void onHide() {
		getOwner().getKnownList().forEachObject(other -> other.getKnownList().updateVisibleObject(getOwner()));
	}

	/**
	 * Re-adds owner to the visualObjects lists of all known objects.
	 */
	public void onHideEnd() {
		getOwner().getKnownList().forEachObject(other -> other.getKnownList().updateVisibleObject(getOwner()));
	}

	/**
	 * Perform tasks on Creature starting to move
	 */
	public void onStartMove() {
		getOwner().getMoveController().setInMove(true);
		SurfaceMaterialService.check(getOwner());
		getOwner().getObserveController().notifyMoveObservers();
		notifyAIOnMove();
	}

	/**
	 * Perform tasks on Creature move in progress
	 */
	public void onMove() {
		SurfaceMaterialService.check(getOwner());
		getOwner().getObserveController().notifyMoveObservers();
		notifyAIOnMove();
		updateZone();
	}

	/**
	 * Perform tasks on Creature stop move
	 */
	public void onStopMove() {
		getOwner().getMoveController().setInMove(false);
		SurfaceMaterialService.check(getOwner());
		getOwner().getObserveController().notifyMoveObservers();
		notifyAIOnMove();
	}

	/**
	 * Notify everyone in knownlist about move event
	 */
	protected void notifyAIOnMove() {
		MovementNotifyTask.getInstance().add(getOwner());
	}

	/**
	 * Zone update mask management
	 */
	public final void updateZone() {
		ZoneUpdateService.getInstance().add(getOwner());
	}

	/**
	 * Will be called by ZoneManager when creature enters specific zone
	 */
	public void onEnterZone(ZoneInstance zoneInstance) {
	}

	/**
	 * Will be called by ZoneManager when player leaves specific zone
	 */
	public void onLeaveZone(ZoneInstance zoneInstance) {
	}

	/**
	 * Perform tasks on Creature death.<br>
	 * Should ONLY be called from {@link com.aionemu.gameserver.model.stats.container.CreatureLifeStats} to avoid duplicate death events.
	 */
	public void onDie(Creature lastAttacker) {
		getOwner().getMoveController().abortMove();
		getOwner().setCasting(null);
		getOwner().getEffectController().removeAllEffects();
		if (getOwner() instanceof Player && ((Player) getOwner()).getIsFlyingBeforeDeath()) {
			getOwner().unsetState(CreatureState.ACTIVE);
			getOwner().setState(CreatureState.FLOATING_CORPSE);
		} else
			getOwner().setState(CreatureState.DEAD);
		getOwner().getObserveController().notifyDeathObservers(lastAttacker);
		PacketSendUtility.broadcastPacketAndReceive(getOwner(),
			new SM_EMOTION(getOwner(), EmotionType.DIE, 0, getOwner().equals(lastAttacker) ? 0 : lastAttacker.getObjectId()));
		getOwner().getKnownList().forEachObject(o -> {
			if (o instanceof Creature creature)
				creature.getAggroList().stopHating(getOwner());
		});
	}

	/**
	 * Called when the creature gains or loses hate towards the attacker
	 */
	public void onAddHate(Creature attacker, boolean isNewInAggroList) {
		getOwner().getAi().onCreatureEvent(AIEventType.ATTACK, attacker);
	}

	/**
	 * Perform tasks when Creature was attacked
	 */
	public final void onAttack(Creature creature, int damage, AttackStatus attackStatus) {
		onAttack(creature, null, TYPE.REGULAR, damage, true, LOG.REGULAR, attackStatus, HopType.DAMAGE);
	}

	public final void onAttack(Creature creature, int damage, AttackStatus attackStatus, Effect criticalProcEffect) {
		onAttack(creature, null, TYPE.REGULAR, damage, true, LOG.REGULAR, attackStatus, HopType.DAMAGE, criticalProcEffect, false);
	}

	public final void onAttack(Effect effect, TYPE type, int damage, boolean notifyAttack, LOG logId, HopType hopType) {
		onAttack(effect, type, damage, notifyAttack, logId, hopType, false);
	}

	/**
	 * Perform tasks when Creature was attacked by a periodic effect. Its critical hits are only visible in the attack status packet, since the cast
	 * result was already sent when the effect started.
	 */
	public final void onAttack(Effect effect, TYPE type, int damage, boolean notifyAttack, LOG logId, HopType hopType, boolean criticalHit) {
		onAttack(effect.getEffector(), effect, type, damage, notifyAttack, logId, effect.getAttackStatus(), hopType, null, criticalHit);
	}

	public final void onAttack(Creature attacker, Effect effect, TYPE type, int damage, boolean notifyAttack, LOG logId, AttackStatus status,
		HopType hopType) {
		onAttack(attacker, effect, type, damage, notifyAttack, logId, status, hopType, null, false);
	}

	/**
	 * Perform tasks when Creature was attacked
	 * 
	 * @param attacker
	 *          creature the damage is credited to, which is not always the effector (reflected and protected damage)
	 * @param effect
	 *          effect which dealt the damage, null for auto attacks
	 * @param notifyAttack
	 *          whether the hit may interrupt casts and notify attack observers
	 * @param criticalProcEffect
	 *          stumble which procced from an earlier critical hit and is applied on top of this damage, null if none procced
	 * @param criticalHit
	 *          whether the attack status packet must mark this damage as a critical hit
	 */
	protected void onAttack(Creature attacker, Effect effect, TYPE type, int damage, boolean notifyAttack, LOG logId, AttackStatus status,
		HopType hopType, Effect criticalProcEffect, boolean criticalHit) {
		if (!getOwner().isSpawned())
			return;
		if (damage != 0 && notifyAttack) {
			Skill skill = getOwner().getCastingSkill();
			if (skill != null) {
				if (skill.getSkillMethod() == SkillMethod.ITEM) {
					cancelCurrentSkill(attacker);
				} else {
					int cancelRate = skill.getSkillTemplate().getCancelRate();
					if (cancelRate > 0) {
						int concentration = getOwner().getGameStats().getStat(StatEnum.CONCENTRATION, 0).getCurrent();
						float maxHp = getOwner().getGameStats().getMaxHp().getCurrent();
						// chance per mille, driven by the share of max HP the hit took. Skills with an extreme cancel rate, like Return, Bandage Heal and
						// Herb Treatment, exceed 1000 for any noticeable hit and are therefore always interrupted.
						int cancelChance = (int) (damage / maxHp * cancelRate * 100 * (getOwner().getCancelLevel() / 100f) - concentration);
						if (cancelChance > 0 && Rnd.get(1, 1000) <= cancelChance)
							cancelCurrentSkill(attacker);
					}
				}
			}
			getOwner().getObserveController().notifyAttackedObservers(attacker, effect == null ? 0 : effect.getSkillId());
		}

		getOwner().getAggroList().addDamage(attacker, damage, notifyAttack, hopType, effect != null);

		// notify all NPC's around that creature is attacking me
		getOwner().getKnownList().forEachNpc(npc -> npc.getAi().onCreatureEvent(AIEventType.CREATURE_NEEDS_SUPPORT, getOwner()));
		getOwner().getLifeStats().reduceHp(type, damage, effect == null ? 0 : effect.getSkillId(), logId, attacker, criticalHit);
		getOwner().incrementAttackedCount();

		if (!getOwner().isDead() && attacker instanceof Player player) {
			if (criticalProcEffect != null) {
				criticalProcEffect.applyEffect();
			}
			if ((effect == null || effect.getEffector() == player && effect.tryActivateGodstone()) && status != AttackStatus.DODGE && status != AttackStatus.RESIST)
				calculateGodStoneEffects(player);
		}
		if (effect != null && type == TYPE.DELAYDAMAGE)
			effect.broadcastHate();
	}

	private void calculateGodStoneEffects(Player attacker) {
		applyGodStoneEffect(attacker, attacker.getEquipment().getMainHandWeapon(), true);
		applyGodStoneEffect(attacker, attacker.getEquipment().getOffHandWeapon(), false);
	}

	private void applyGodStoneEffect(Player attacker, Item weapon, boolean isMainHandWeapon) {
		if (weapon == null || !weapon.hasGodStone())
			return;
		GodStone godStone = weapon.getGodStone();
		if (!godStone.tryActivate(isMainHandWeapon, getOwner()))
			return;

		GodstoneInfo godstoneInfo = godStone.getGodstoneInfo();
		Skill skill = SkillEngine.getInstance().getSkill(attacker, godstoneInfo.getSkillId(), godstoneInfo.getSkillLevel(), getOwner(), godStone.getItemTemplate());
		skill.setFirstTargetRangeCheck(false);
		if (!skill.canUseSkill(CastState.CAST_START))
			return;
		Effect effect = new Effect(skill, getOwner());
		effect.initialize();
		effect.applyEffect();
		PacketSendUtility.sendPacket(attacker, SM_SYSTEM_MESSAGE.STR_SKILL_PROC_EFFECT_OCCURRED(skill.getSkillTemplate().getL10n()));
		// Illusion Godstones
		if (godstoneInfo.getBreakProb() > 0) {
			godStone.increaseActivatedCount();
			if (godStone.getActivatedCount() > godstoneInfo.getNonBreakCount() && Rnd.get(1, 1000) <= godstoneInfo.getBreakProb()) {
				// TODO: Delay 10 Minutes, send messages etc
				// PacketSendUtility.sendPacket(owner, SM_SYSTEM_MESSAGE.STR_MSG_BREAK_PROC_REMAIN_START(equippedItem.getL10n(),
				// itemTemplate.getL10nId()));
				weapon.setGodStone(null);
				PacketSendUtility.sendPacket(attacker, SM_SYSTEM_MESSAGE.STR_MSG_BREAK_PROC(weapon.getL10n(), godStone.getL10n()));
				ItemPacketService.updateItemAfterInfoChange(attacker, weapon);
			}
		}
	}

	/**
	 * Perform reward operation
	 */
	public void doReward() {
	}

	public void onDialogRequest(Player player) {
	}

	/**
	 * Checks the rate of the auto attacks a client announces for a summon or mercenary it controls. One that comes too fast is to be dropped without
	 * a response, since the client keeps the attack going on its own.
	 *
	 * @return True if the auto attack may go through
	 */
	protected boolean checkClientAttackRate(AttackRateBalance rateBalance, long interval, Player master, int clientHitTime) {
		// Stricter than retail: the retail server keeps a balance of 500 ms (reset every 60 s, capped at 700) that lateness fills and early attacks
		// drain, while AttackRateBalance starts at none and banks at most half an interval of lateness.
		int attackSpeed = getOwner().getGameStats().getAttackSpeed().getCurrent();
		if (rateBalance.tryAccept(interval, attackSpeed))
			return true;
		MotionAudit.recordSummonAttack(master, interval, clientHitTime, 0, false);
		MotionAudit.log(master, "attacked with " + getOwner().getName() + " after " + interval + " ms at " + attackSpeed + " ms attack speed, "
			+ rateBalance.getCheckedHeadStartMillis() + " ms ahead in total");
		return false;
	}

	public void attackTarget(Creature target, int time, boolean skipChecks) {
		attackTarget(target, time, null, null, skipChecks);
	}

	/**
	 * @param typeAnimation
	 *          The attack of its template the client used for a creature it controls, or null to pick it here
	 * @param animation
	 *          The attack animation the hit time belongs to: the one the client played for its player or a creature it controls, or the one an
	 *          NPC chose with its hit time. Null to pick it here.
	 */
	public void attackTarget(Creature target, int time, AttackTypeAnimation typeAnimation, AttackAnimation animation, boolean skipChecks) {
		boolean addAttackObservers = true;
		if (!skipChecks
			&& (target == null || getOwner().isDeadOrDoomed() || !getOwner().canAttack() || !getOwner().isSpawned())) {
			return;
		}
		if (getOwner() instanceof Player player)
			player.blockQuitting();
		if (target instanceof Player player)
			player.blockQuitting();

		// Calculate and apply damage
		AttackAnimation attackAnimation = AttackAnimation.ANIMATION_0;
		AttackTypeAnimation attackTypeAnimation = AttackTypeAnimation.MELEE;
		List<AttackResult> attackResult;

		Set<CalculationType> calculationTypes = EnumSet.of(CalculationType.APPLY_POWER_SHARD_DAMAGE, CalculationType.REMOVE_POWER_SHARD);
		if (getOwner() instanceof Player p && p.getEquipment().isDualWeaponEquipped())
			calculationTypes.add(CalculationType.DUAL_WIELD);
		if (getOwner().getAttackType() == ItemAttackType.PHYSICAL)
			attackResult = AttackUtil.calculatePhysAttackResult(getOwner(), target, calculationTypes);
		else {
			attackResult = AttackUtil.calculateMagAttackResult(getOwner(), target, getOwner().getAttackType().getMagicalElement(), calculationTypes);
			attackAnimation = AttackAnimation.ANIMATION_1;
		}
		if (getOwner() instanceof Npc) {
			if (animation == null)
				attackAnimation = getOwner().getAi().modifyAttackAnimation(attackAnimation);
			attackTypeAnimation = getOwner().getAi().getAttackTypeAnimation(target);
		}
		if (typeAnimation != null)
			attackTypeAnimation = typeAnimation;
		if (animation != null)
			attackAnimation = animation;

		int damage = 0;
		for (AttackResult result : attackResult) {
			if (result.getAttackStatus() == AttackStatus.RESIST || result.getAttackStatus() == AttackStatus.DODGE)
				addAttackObservers = false;
			damage += result.getDamage();
		}

		AttackStatus firstAttackStatus = AttackStatus.getBaseStatus(attackResult.getFirst().getAttackStatus());
		Effect criticalProcEffect = null;
		if (getOwner() instanceof Player player && firstAttackStatus == AttackStatus.CRITICAL && Rnd.chance() < SkillEngine.CRITICAL_PROC_CHANCE) {
			criticalProcEffect = SkillEngine.getInstance().createCriticalProcEffect(player, target);
			if (criticalProcEffect != null && (criticalProcEffect.getEffectResult() == EffectResult.DODGE || criticalProcEffect.getEffectResult() == EffectResult.RESIST))
				criticalProcEffect = null;
		}
		PacketSendUtility.broadcastPacketAndReceive(getOwner(),
			new SM_ATTACK(getOwner(), target, getOwner().getGameStats().getAttackCounter(), time, attackTypeAnimation, attackAnimation, attackResult, criticalProcEffect),
			AIEventType.CREATURE_NEEDS_HELP);

		getOwner().getGameStats().increaseAttackCounter();
		if (target instanceof Player player) // whatever the outcome
			player.getHotspot().blockUseForTenSeconds();
		if (addAttackObservers) {
			getOwner().getObserveController().notifyAttackObservers(target, 0);
		}

		List<ShieldDamage> shieldDamages = attackResult.stream().flatMap(result -> result.getShieldDamages().stream()).toList();
		if (time == 0) {
			ShieldDamage.applyAll(shieldDamages, true);
			target.getController().onAttack(getOwner(), damage, firstAttackStatus, criticalProcEffect);
			ShieldDamage.applyAll(shieldDamages, false);
		} else {
			boolean lethalHitLatched = target.getLifeStats().latchLethalHit(getOwner(), damage);
			ThreadPoolManager.getInstance().schedule(
				new DelayedOnAttack(target, getOwner(), damage, firstAttackStatus, criticalProcEffect, shieldDamages, lethalHitLatched), time);
		}
	}

	/**
	 * Handle dialog select: getOwner() is the target or dialog sender, the given player is the one who clicked the dialog
	 */
	public void onDialogSelect(int dialogActionId, int prevDialogId, Player player, int questId, int extendedRewardIndex) {
	}

	public boolean hasTask(TaskId taskId) {
		return tasks.containsKey(taskId);
	}

	public boolean hasScheduledTask(TaskId taskId) {
		Future<?> task = tasks.get(taskId);
		return task != null && !task.isDone();
	}

	public boolean addTaskIfNotScheduled(TaskId taskId, Future<?> task) {
		return tasks.compute(taskId, (_, current) -> current == null || current.isDone() ? task : current) == task;
	}

	public Future<?> getTask(TaskId taskId) {
		return tasks.get(taskId);
	}

	public Future<?> getAndRemoveTask(TaskId taskId) {
		return tasks.remove(taskId);
	}

	/**
	 * @return True if the given task was still registered under this id and has been removed.
	 */
	public boolean removeTask(TaskId taskId, Future<?> task) {
		return tasks.remove(taskId, task);
	}

	public Future<?> cancelTask(TaskId taskId) {
		Future<?> task = getAndRemoveTask(taskId);
		if (task != null) {
			task.cancel(false);
		}
		return task;
	}

	public boolean cancelTaskIfPresent(TaskId taskId, Future<?> task) {
		if (tasks.remove(taskId, task)) {
			task.cancel(false);
			return true;
		}
		return false;
	}

	/**
	 * If task already exist - it will be canceled
	 */
	public void addTask(TaskId taskId, Future<?> task) {
		tasks.compute(taskId, (_, oldTask) -> {
			if (oldTask != null) {
				oldTask.cancel(false);
				if (taskId == TaskId.DESPAWN) {
					log.warn("Despawn task for {} was cancelled and replaced with another one, possibly delaying the intended despawn time", getOwner());
				}
			}
			return task;
		});
	}

	/**
	 * Cancel all tasks associated with this controller
	 */
	public void cancelAllTasks() {
		for (Future<?> task : tasks.values()) {
			if (task != null)
				task.cancel(false);
		}
		tasks.clear();
	}

	@Override
	public void onDelete() {
		cancelAllTasks();
		super.onDelete();
	}

	/**
	 * Die by reducing HP to 0
	 */
	public boolean die() {
		return die(null, null, getOwner());
	}

	public boolean die(Creature lastAttacker) {
		return die(null, null, lastAttacker);
	}

	public boolean die(TYPE type, LOG log, Creature lastAttacker) {
		return getOwner().getLifeStats().reduceHp(type, Integer.MAX_VALUE, 0, log, lastAttacker) == 0;
	}

	/**
	 * Use skill with default level 1
	 */
	public final boolean useSkill(int skillId) {
		return useSkill(skillId, 1);
	}

	/**
	 * @return true if successful usage
	 */
	public final boolean useSkill(int skillId, int skillLevel) {
		return useSkill(skillId, skillLevel, null);
	}

	/**
	 * @param clientHitTime
	 *          Hit time the client reported for a creature it controls, or null if the server determines it
	 * @return true if successful usage
	 */
	public boolean useSkill(int skillId, int skillLevel, Integer clientHitTime) {
		try {
			Creature creature = getOwner();
			Skill skill = SkillEngine.getInstance().getSkill(creature, skillId, skillLevel, creature.getTarget());
			if (skill != null) {
				if (clientHitTime != null)
					skill.setClientHitTime(clientHitTime);
				return skill.useSkill();
			}
		} catch (Exception ex) {
			log.error("Exception during skill use: {}", skillId, ex);
		}
		return false;
	}

	public boolean useChargeSkill(Skill startSkill, long chargeTimeMillis) {
		SkillChargeCondition chargeCondition = startSkill.getSkillTemplate().getSkillChargeCondition();
		ChargeSkillEntry chargeSkill = chargeCondition == null ? null : DataManager.SKILL_CHARGE_DATA.getChargedSkillEntry(chargeCondition.getValue());
		if (chargeSkill == null) {
			if (getOwner() instanceof Player player)
				AuditLogger.log(player, "used charge skill " + startSkill.getSkillId() + ", which has no charge data");
			return false;
		}
		int minChargeMillis = Math.round(chargeSkill.getMinTime() * startSkill.getCastSpeedForAnimationBoostAndChargeSkills());
		if (chargeTimeMillis < minChargeMillis) {
			if (getOwner() instanceof Player player) // network jitter moves the measured charge time either way, so an early release is only audited
				MotionAudit.log(player, "released charge skill " + startSkill.getSkillId() + " after " + chargeTimeMillis + " ms, needs "
					+ minChargeMillis + " ms (" + chargeSkill.getMinTime() + " ms at cast speed " + startSkill.getCastSpeedForAnimationBoostAndChargeSkills()
					+ ")");
			return false;
		}
		try {
			int index = 0, chargeTimeSum = 0;
			for (ChargedSkill skill : chargeSkill.getSkills()) {
				chargeTimeSum += (int) (skill.getTime() * startSkill.getCastSpeedForAnimationBoostAndChargeSkills());
				if (chargeTimeSum >= chargeTimeMillis || ++index == chargeSkill.getSkills().size() - 1)
					break;
			}
			int skillId = chargeSkill.getSkills().get(index).getId();
			ChargeSkill skill = SkillEngine.getInstance().getChargeSkill(getOwner(), skillId, startSkill.getSkillLevel(), index + 1, startSkill);
			if (skill != null)
				return skill.useSkill();
		} catch (Exception ex) {
			log.error("Could not use charge skill {} with charge time {}", startSkill.getSkillId(), chargeTimeMillis, ex);
		} finally {
			startSkill.cancelCast();
		}
		return false;
	}

	public Skill abortCast() {
		Creature creature = getOwner();
		Skill castingSkill = creature.getCastingSkill();
		if (castingSkill != null) {
			castingSkill.cancelCast();
			creature.setCasting(null);
		}
		if (creature instanceof Npc npc) {
			creature.getAi().setSubStateIfNot(AISubState.NONE);
			npc.getGameStats().setLastSkill(null);
		}
		return castingSkill;
	}

	public void cancelCurrentSkill(Creature lastAttacker) {
		cancelCurrentSkill(lastAttacker, null);
	}

	/**
	 * Cancel current skill and remove cooldown
	 */
	public void cancelCurrentSkill(Creature lastAttacker, SM_SYSTEM_MESSAGE msg) {
		Skill castingSkill = abortCast();
		if (castingSkill == null)
			return;

		PacketSendUtility.broadcastPacketAndReceive(getOwner(), new SM_SKILL_CANCEL(getOwner(), castingSkill.getSkillTemplate().getSkillId()));
		if (getOwner().getAi() instanceof NpcAI npcAI) {
				npcAI.onGeneralEvent(AIEventType.ATTACK_COMPLETE);
		}
		if (lastAttacker instanceof Player) {
			PacketSendUtility.sendPacket((Player) lastAttacker, SM_SYSTEM_MESSAGE.STR_SKILL_TARGET_SKILL_CANCELED());
		}
	}

	/**
	 * Cancel use Item
	 */
	public void cancelUseItem() {
	}

	public synchronized MaterialSkillUsage getOrCreateMaterialSkillUsage() {
		if (materialSkillUsage == null)
			materialSkillUsage = new MaterialSkillUsage();
		return materialSkillUsage;
	}

	@Override
	public void onAfterSpawn() {
		super.onAfterSpawn();
		getOwner().revalidateZones();
	}

	@Override
	public void onDespawn() {
		super.onDespawn();
		cancelTask(TaskId.DECAY);
		getOwner().getMoveController().abortMove();
		getOwner().getAggroList().clear();
	}

	private static final class DelayedOnAttack implements Runnable {

		private Creature target;
		private Creature creature;
		private int finalDamage;
		private AttackStatus attackStatus;
		private Effect criticalProcEffect;
		private final List<ShieldDamage> shieldDamages;
		private final boolean lethalHitLatched;

		private DelayedOnAttack(Creature target, Creature creature, int finalDamage, AttackStatus attackStatus, Effect criticalProcEffect,
			List<ShieldDamage> shieldDamages, boolean lethalHitLatched) {
			this.target = target;
			this.creature = creature;
			this.finalDamage = finalDamage;
			this.attackStatus = attackStatus;
			this.criticalProcEffect = criticalProcEffect;
			this.shieldDamages = shieldDamages;
			this.lethalHitLatched = lethalHitLatched;
		}

		@Override
		public void run() {
			try {
				ShieldDamage.applyAll(shieldDamages, true); // reflected damage hits the attacker before the hit itself lands
				target.getController().onAttack(creature, finalDamage, attackStatus, criticalProcEffect);
			} finally {
				try {
					ShieldDamage.applyAll(shieldDamages, false); // protected damage
				} finally {
					if (lethalHitLatched)
						target.getLifeStats().releaseLethalHit();
					target = null;
					creature = null;
					criticalProcEffect = null;
				}
			}
		}

	}

}
