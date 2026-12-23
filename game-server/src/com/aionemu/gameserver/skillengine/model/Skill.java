package com.aionemu.gameserver.skillengine.model;

import static com.aionemu.gameserver.model.items.ItemUseAnimation.*;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.ai.handler.ShoutEventHandler;
import com.aionemu.gameserver.ai.manager.SkillAttackManager;
import com.aionemu.gameserver.ai.state.NpcUseSkillState;
import com.aionemu.gameserver.configs.main.CustomConfig;
import com.aionemu.gameserver.configs.main.GSConfig;
import com.aionemu.gameserver.configs.main.SecurityConfig;
import com.aionemu.gameserver.controllers.attack.AttackStatus;
import com.aionemu.gameserver.controllers.observer.StartMovingListener;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.dataholders.MotionData.AnimationTimes;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Item;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.skill.NpcSkillEntry;
import com.aionemu.gameserver.model.stats.container.StatEnum;
import com.aionemu.gameserver.model.templates.item.ItemTemplate;
import com.aionemu.gameserver.network.aion.serverpackets.SM_CASTSPELL;
import com.aionemu.gameserver.network.aion.serverpackets.SM_CASTSPELL_RESULT;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ITEM_USAGE_ANIMATION;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.questEngine.QuestEngine;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.services.EarlyForcedMoveService;
import com.aionemu.gameserver.services.HitDelayService;
import com.aionemu.gameserver.services.NpcMotionService;
import com.aionemu.gameserver.services.RecallService;
import com.aionemu.gameserver.services.abyss.AbyssService;
import com.aionemu.gameserver.services.item.ItemPacketService.ItemUpdateType;
import com.aionemu.gameserver.skillengine.SkillEngine;
import com.aionemu.gameserver.skillengine.action.Action;
import com.aionemu.gameserver.skillengine.action.Actions;
import com.aionemu.gameserver.skillengine.condition.*;
import com.aionemu.gameserver.skillengine.effect.AbnormalState;
import com.aionemu.gameserver.skillengine.effect.EffectTemplate;
import com.aionemu.gameserver.skillengine.effect.EffectType;
import com.aionemu.gameserver.skillengine.effect.FearEffect;
import com.aionemu.gameserver.skillengine.effect.HideEffect;
import com.aionemu.gameserver.skillengine.effect.RootEffect;
import com.aionemu.gameserver.skillengine.effect.SleepEffect;
import com.aionemu.gameserver.skillengine.properties.FirstTargetAttribute;
import com.aionemu.gameserver.skillengine.properties.Properties;
import com.aionemu.gameserver.skillengine.properties.Properties.CastState;
import com.aionemu.gameserver.skillengine.properties.TargetRangeAttribute;
import com.aionemu.gameserver.skillengine.properties.TargetRelationAttribute;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.utils.audit.AuditLogger;

/**
 * @author ATracer, Wakizashi, Neon
 */
public class Skill {

	private static final Logger log = LoggerFactory.getLogger(Skill.class);

	/**
	 * A player's move this soon after the cast start does not cancel the cast.
	 */
	public static final int MOVE_CANCEL_GRACE_MILLIS = 100;

	private final List<Creature> effectedList;
	private Creature firstTarget;
	protected final Creature effector;
	private final int skillLevel;
	protected SkillMethod skillMethod;
	protected final StartMovingListener moveListener;
	private final SkillTemplate skillTemplate;
	private boolean firstTargetRangeCheck = true;
	private final ItemTemplate itemTemplate;
	private int itemObjectId = 0;
	private int targetType;
	private boolean chainSuccess = true;
	private boolean isCancelled = false;
	private boolean blockedPenaltySkill = false;
	private float x;
	private float y;
	private float z;
	private byte h;
	private int boostSkillCost;
	/**
	 * Duration that depends on BOOST_CASTING_TIME
	 */
	private int baseCastDuration;
	private int castDuration;
	private int clientHitTime; // from CM_CASTSPELL
	private int hitTime; // time when effect is applied
	private float castSpeedForAnimationBoostAndChargeSkills; // cast speed can boost the animation time of the current skill and the hit time of the following skill
	private long castStartTime;
	private boolean chainResetOnCastStart;
	private NpcUseSkillState npcSkillUseState;

	public enum SkillMethod {
		CAST,
		ITEM,
		PASSIVE,
		PROVOKED,
		PENALTY
	}

	/**
	 * Each skill is a separate object upon invocation Skill level will be populated from player SkillList
	 */
	public Skill(SkillTemplate skillTemplate, Player effector, Creature firstTarget) {
		this(skillTemplate, effector, effector.getSkillList().getSkillLevel(skillTemplate.getSkillId()), firstTarget, null);
	}

	public Skill(SkillTemplate skillTemplate, Player effector, Creature firstTarget, int skillLevel) {
		this(skillTemplate, effector, skillLevel, firstTarget, null);
	}

	public Skill(SkillTemplate skillTemplate, Creature effector, int skillLvl, Creature firstTarget, ItemTemplate itemTemplate) {
		this.effectedList = new ArrayList<>();
		this.moveListener = new StartMovingListener();
		this.firstTarget = firstTarget;
		this.skillLevel = skillLvl;
		this.skillTemplate = skillTemplate;
		this.effector = effector;
		this.baseCastDuration = skillTemplate.getDuration();
		this.castDuration = skillTemplate.getDuration();
		this.itemTemplate = itemTemplate;
		initializeSkillMethod();
	}

	protected void initializeSkillMethod() {
		if (itemTemplate != null)
			skillMethod = SkillMethod.ITEM;
		else if (skillTemplate.isPassive())
			skillMethod = SkillMethod.PASSIVE;
		else if (skillTemplate.isProvoked())
			skillMethod = SkillMethod.PROVOKED;
		else
			skillMethod = SkillMethod.CAST;
	}

	/**
	 * Check if the skill can be used
	 *
	 * @return True if the skill can be used
	 */
	public boolean canUseSkill(CastState castState) {
		Properties properties = skillTemplate.getProperties();
		if (properties != null && !properties.validate(this, castState)) {
			log.debug("properties failed");
			return false;
		}

		if (!preCastCheck(castState))
			return false;

		if (castState == CastState.CAST_START && isInvalidRecall())
			return false;

		// check for counter skill
		if (effector instanceof Player player) {
			if (skillTemplate.getCounterSkill() != null) {
				long time = player.getLastCounterSkill(skillTemplate.getCounterSkill());
				if ((time + 5000) < System.currentTimeMillis()) {
					log.debug("chain skill failed, too late");
					return false;
				}
			}

			if (skillMethod == SkillMethod.ITEM && baseCastDuration > 0 && player.getMoveController().isInMove()) {
				PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_ITEM_CANCELED());
				return false;
			}
		}

		if (castState == CastState.CAST_START && !canPayCastCosts())
			return false;

		return validateEffectedList();
	}

	/**
	 * Checks the costs the cast will have to pay when it ends, without paying them, so that a cast which cannot be afforded never starts (example:
	 * Dimensional Fragments for Summon Group Member, skillId: 3777).
	 *
	 * @return True, if all costs can be paid
	 */
	private boolean canPayCastCosts() {
		Conditions endConditions = skillTemplate.getEndConditions();
		if (endConditions != null && !endConditions.canValidate(this))
			return false;
		Actions skillActions = skillTemplate.getActions();
		if (skillActions == null)
			return true;
		for (Action action : skillActions.getActions())
			if (!action.canAct(this))
				return false;
		return true;
	}

	private boolean validateEffectedList() {
		if (effector instanceof Player player) {
			if (canUseSkill(player)) {
				if (!canTargetFirstTarget()) {
					if (getTargetRangeAttribute() != TargetRangeAttribute.AREA) {
						PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_SKILL_TARGET_IS_NOT_VALID());
						return false;
					}
					effectedList.remove(firstTarget); // everyone else in the area is still hit
				}
				effectedList.removeIf(effected -> !isValidTarget(player, effected));
			} else {
				effectedList.clear();
			}
		} else if (isFirstTargetGone()) {
			return false;
		} else if (!canTargetFirstTarget()) {
			effectedList.remove(firstTarget);
			return true; // a non-player cast (npc or summon) still goes off, just without a first target it cannot see or that died
		}

		if (targetType == 0 && effectedList.isEmpty()) { // target selected but no target will be hit
			if (getTargetRangeAttribute() != TargetRangeAttribute.AREA) { // don't restrict AoE activation
				if (effector instanceof Player player)
					PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_SKILL_TARGET_IS_NOT_VALID());
				return false;
			}
		}

		return true;
	}

	private boolean canUseSkill(Player player) {
		if (player.isUsingFlightTransporterOrWindstream())
			return false;
		if (!getSkillTemplate().hasEvadeEffect() && player.getEffectController().isInAnyAbnormalState(AbnormalState.CANT_ATTACK_STATE))
			return false;
		if (player.getStore() != null)
			return false;
		return true;
	}

	/**
	 * @return True if the skill must not reach enemies, which a duel partner is for the time of the duel.
	 */
	private boolean isFriendOnlySkill() {
		TargetRelationAttribute relation = getSkillTemplate().getProperties().getTargetRelation();
		return relation != TargetRelationAttribute.ENEMY && relation != TargetRelationAttribute.ALL;
	}

	private boolean isValidTarget(Player player, Creature target) {
		if (!(target.equals(firstTarget) ? player.canTarget(target) : player.canAffect(target)))
			return false;
		if (target instanceof Player targetPlayer) {
			if (targetPlayer.isUsingFlightTransporterOrWindstream())
				return false;
			if (target.getRace() != player.getRace()) {
				if (!target.isEnemyFrom(player))
					return false;
			} else if (targetPlayer.isDueling(player) && isFriendOnlySkill()) {
				PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_SKILL_TARGET_IS_NOT_VALID());
				return false;
			}
		}

		if (target.getLifeStats().isDoomed() && !isNonTargetAOE())
			return false;

		if (target.isDead() && !getSkillTemplate().hasResurrectEffect() && !isNonTargetAOE()) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_SKILL_TARGET_IS_NOT_VALID());
			return false;
		}

		// cant resurrect non players and non dead
		if (getSkillTemplate().hasResurrectEffect() && (!(target instanceof Player) || !target.isDead()))
			return false;

		return true;
	}

	/**
	 * Skill entry point
	 *
	 * @return true if usage is successful
	 */
	public boolean useSkill() {
		return useSkill(SecurityConfig.CHECK_ANIMATIONS, true);
	}

	public boolean useNoAnimationSkill() {
		return useSkill(false, true);
	}

	public boolean useWithoutPropSkill() {
		return useSkill(false, false);
	}

	private boolean useSkill(boolean checkAnimation, boolean checkproperties) {
		boostSkillCost = 0;
		effector.getObserveController().notifyBoostSkillCostObservers(this);

		if (checkproperties && !canUseSkill(CastState.CAST_START))
			return false;

		if (chainResetOnCastStart && effector instanceof Player player)
			player.getChainSkills().resetChain();

		updateCastDurationAndSpeed();
		updateHitTime(checkAnimation);

		NpcAI castingAi = effector instanceof Npc castingNpc && castingNpc.getAi() instanceof NpcAI npcAi ? npcAi : null;
		boolean npcCast = castingAi != null && (skillMethod == SkillMethod.CAST || skillMethod == SkillMethod.ITEM);
		if (!npcCast) {
			// Keep the player observer order unchanged. NPC casts register ownership before any reentrant observer work.
			if (skillMethod == SkillMethod.CAST || skillMethod == SkillMethod.ITEM)
				effector.getObserveController().notifyStartSkillCastObservers(this);
			if (effector instanceof Npc npc)
				npc.getMoveController().stopForFightCast();
		}

		// Register NPC cast ownership before publishing it as current. Cancellation and setup serialize on the cast lock of the creature.
		if (npcCast && effector instanceof Npc npc) {
			synchronized (effector.getCastLock()) {
				npcSkillUseState = castingAi.registerSkillUse(this, skillTemplate.getSkillId());
				if (npcSkillUseState == null)
					return false;
				npcSkillUseState.expectResultWithin(castDuration);
				effector.setCasting(this);
			}
			effector.getObserveController().notifyStartSkillCastObservers(this);
			if (effector.getCastingSkill() != this || isCancelled)
				return true; // a reentrant observer already canceled or replaced this cast; do not run stale setup
			npc.getMoveController().stopForFightCast();
		} else if (!(effector instanceof Player)) {
			synchronized (effector.getCastLock()) {
				effector.setCasting(this);
			}
		} else {
			effector.setCasting(this);
		}

		// send packets to start casting
		if (skillMethod == SkillMethod.CAST || skillMethod == SkillMethod.ITEM) {
			castStartTime = System.currentTimeMillis();
			startCast();
			if (effector instanceof Npc npc && !(npc.getAi() instanceof NpcAI npcAI && npcAI.isInState(AIState.FIGHT)))
				npc.getMoveController().pauseForSkill(); // fighting NPCs already stopped in stopForFightCast
		}

		if (effector instanceof Player && (skillMethod == SkillMethod.CAST || skillMethod == SkillMethod.ITEM))
			moveListener.ignoreMovesUntil(castStartTime + MOVE_CANCEL_GRACE_MILLIS);
		effector.getObserveController().attach(moveListener);

		if (effector instanceof Npc npc) {
			// the NPC plays the animation after the cast time and neither attacks, chases nor switches its target until it is over
			npc.getGameStats().setAnimationEnd(System.currentTimeMillis() + castDuration + NpcMotionService.calculateSkillRecoveryMillis(npc, skillTemplate));
			NpcSkillEntry currentNpcSkillEntry = npc.getGameStats().getLastSkill();
			if (currentNpcSkillEntry != null) {
				long cooldownEnd = System.currentTimeMillis() + castDuration + SkillAttackManager.cooldownOf(currentNpcSkillEntry);
				npc.setSkillCoolDown(currentNpcSkillEntry.getSkillId(), Math.max(npc.getSkillCoolDown(currentNpcSkillEntry.getSkillId()), cooldownEnd));
				npc.getGameStats().setNextSkillDelay(currentNpcSkillEntry.getNextSkillTime());
			} else {
				npc.getGameStats().setNextSkillDelay(-1);
			}
		}
		effector.getAi().onStartUseSkill(skillTemplate, skillLevel);
		if (skillTemplate.isCharge()) {
			scheduleCastEnd(this::cancelCurrentSkillCast, castDuration);
		} else if (castDuration > 0) {
			scheduleCastEnd(this::endCast, castDuration);
		} else {
			runCastEnd(this::endCast);
		}
		return true;
	}

	/**
	 * Runs the end (or cancel) of this cast after the delay, ordered with the other events of an NPC effector.
	 */
	private void scheduleCastEnd(Runnable action, long delayMs) {
		if (effector instanceof Npc npc)
			npc.getWorkQueue().runLater(action, delayMs);
		else
			ThreadPoolManager.getInstance().schedule(action, delayMs);
	}

	/**
	 * Runs the end of this cast right away, ordered with the other events of an NPC effector.
	 */
	private void runCastEnd(Runnable action) {
		if (effector instanceof Npc npc)
			npc.getWorkQueue().run(action);
		else
			action.run();
	}

	private void setCooldowns() {
		int cooldown = effector.getSkillCooldown(skillTemplate);
		if (cooldown != 0) {
			if (skillTemplate.getCooldownDeltaLv() != 0)
				cooldown = cooldown + skillTemplate.getCooldownDeltaLv() * skillLevel;
			effector.setSkillCoolDown(skillTemplate.getCooldownId(), cooldown * 100 + System.currentTimeMillis());
		}
	}

	public int getCooldown() {
		int cooldown = effector.getSkillCooldown(skillTemplate);
		if (cooldown != 0)
			if (skillTemplate.getCooldownDeltaLv() != 0)
				cooldown = cooldown + skillTemplate.getCooldownDeltaLv() * skillLevel;
		return cooldown;
	}

	protected void updateCastDurationAndSpeed() {
		if (effector instanceof Npc npc) { // TODO: check if all skills should be effected
			castDuration = Math.round(baseCastDuration * (npc.getGameStats().getCastSpeed() / 1000f));
			castSpeedForAnimationBoostAndChargeSkills = 1f;
		} else if (skillTemplate.isCharge()) {
			castDuration = calculateChargeCastDuration();
			castSpeedForAnimationBoostAndChargeSkills = (float) castDuration / baseCastDuration;
		} else {
			castDuration = calculateCastDuration();
			castSpeedForAnimationBoostAndChargeSkills = 1 - effector.getGameStats().getStat(StatEnum.BOOST_CASTING_TIME, 1000).getBonus() / 1000f;
		}
	}

	private int calculateChargeCastDuration() {
		SkillType chargeTimeBonusType = SkillType.NONE;
		// cast/attack speed can affect charge time since 4.8 (https://aionpowerbook.com/powerbook/New_World_Update_-_Skill_Changes#Other_Changes)
		SkillChargeCondition chargeCondition = skillTemplate.getSkillChargeCondition();
		if (chargeCondition != null) {
			int maxCastDuration = 0;
			ChargeSkillEntry skillCharge = DataManager.SKILL_CHARGE_DATA.getChargedSkillEntry(chargeCondition.getValue());
			chargeTimeBonusType = skillCharge.getChargeTimeBonusType();
			for (ChargedSkill chargedSkill : skillCharge.getSkills()) {
				maxCastDuration += chargedSkill.getTime();
			}
			baseCastDuration = maxCastDuration;
		}
		float speedRatio = switch (chargeTimeBonusType) {
			case PHYSICAL -> effector.getGameStats().getAttackSpeedRate();
			case MAGICAL ->
					isCastDurationAffectedByCastSpeed() ? (float) calculateMagicalCastDuration() / baseCastDuration : 1f;
			default -> 1f;
		};
		return (int) (baseCastDuration * (1 - (1 - speedRatio) / 2)); // charge skills are only affected by half of the speed bonus
	}

	private int calculateCastDuration() {
		if (itemTemplate != null)
			return itemTemplate.isCombatActivated() ? baseCastDuration : ((Player) effector).getItemUseDelay(itemTemplate.getCastingDelay());
		//2nd+ time of multicast-skill activation
		if (getMultiCastCount() > 0)
			return 0;
		if (!isCastDurationAffectedByCastSpeed())
			return baseCastDuration;
		return calculateMagicalCastDuration();
	}

	private int calculateMagicalCastDuration() {
		int baseDurationCap = Math.round(baseCastDuration * 0.25f);
		//casting time stats cap 75%
		int castDuration = Math.max(effector.getGameStats().getPositiveReverseStat(StatEnum.BOOST_CASTING_TIME, baseCastDuration), baseDurationCap);
		int boostValue = effector.getGameStats().getPositiveReverseStat(StatEnum.BOOST_CASTING_TIME_SKILL, baseCastDuration);
		StatEnum skillCastBoostStat = getSkillCastBoostStat();
		if (skillCastBoostStat != null)
			boostValue = effector.getGameStats().getPositiveReverseStat(skillCastBoostStat, boostValue);

		int buffDelta = baseCastDuration - boostValue;
		castDuration -= buffDelta;

		if (!isSummonType(skillTemplate.getSubType())) {
			castDuration = Math.max(castDuration, baseDurationCap);
		}
		return Math.max(castDuration, 0);
	}

	private StatEnum getSkillCastBoostStat() {
		return switch (skillTemplate.getSubType()) {
			case SUMMON -> StatEnum.BOOST_CASTING_TIME_SUMMON;
			case SUMMONHOMING -> StatEnum.BOOST_CASTING_TIME_SUMMONHOMING;
			case SUMMONTRAP -> StatEnum.BOOST_CASTING_TIME_TRAP;
			case HEAL -> StatEnum.BOOST_CASTING_TIME_HEAL;
			case ATTACK -> StatEnum.BOOST_CASTING_TIME_ATTACK;
			default -> null;
		};
	}

	private boolean isSummonType(SkillSubType type) {
		return type == SkillSubType.SUMMON || type == SkillSubType.SUMMONHOMING || type == SkillSubType.SUMMONTRAP;
	}

	protected void updateHitTime(boolean checkAnimation) {
		hitTime = clientHitTime;
		if (!checkAnimation || skillMethod != SkillMethod.CAST && skillMethod != SkillMethod.ITEM)
			return;
		if (effector instanceof Npc npc) {
			hitTime = NpcMotionService.calculateSkillHitTime(npc, firstTarget, skillTemplate);
			return;
		}
		if (!(effector instanceof Player player))
			return;

		float animationTimeUntilFirstHit = DataManager.MOTION_DATA.calculateAnimationTimeUntilFirstHit(player, this);
		int toleranceMillis = 1;
		if (skillTemplate.getAmmoSpeed() != 0) {
			float distance = (float) PositionUtil.getDistance(player, firstTarget);
			if (player.getMoveController().isInMove() || firstTarget.getMoveController().isInMove()) // subtract the run distance until ammo is actually fired
				distance -= PositionUtil.calculateMaxCoveredDistance(player, Math.round(animationTimeUntilFirstHit));
			float distanceTolerance = getDistanceTolerance(player, firstTarget);
			float ammoTime = Math.max(0, distance / skillTemplate.getAmmoSpeed() * 1000);
			toleranceMillis += Math.max(0, (int) Math.ceil(distanceTolerance / skillTemplate.getAmmoSpeed() * 1000));
			animationTimeUntilFirstHit += ammoTime;
		}

		int motionDelay = skillTemplate.getMotion() == null ? 0 : skillTemplate.getMotion().getDelay();
		int serverHitTime = motionDelay + Math.round(animationTimeUntilFirstHit);
		if (serverHitTime > clientHitTime) {
			hitTime = serverHitTime;
			if (isSuspiciousClientHitTime(clientHitTime, serverHitTime, toleranceMillis, player)) {
				List<String> uncertainties = collectUncertaintyFactorsForHitTime(player, toleranceMillis);
				String uncertaintyFactors = uncertainties.isEmpty() ? "" : " Uncertainty factors: " + String.join(", ", uncertainties);
				AuditLogger.log(player,
						"modified hit time for skill %d (client < server: %d/%d).%s".formatted(getSkillId(), clientHitTime, serverHitTime, uncertaintyFactors));
			}
		}
	}

	private float getDistanceTolerance(Player player, Creature target) {
		long nowMillis = System.currentTimeMillis();
		// even when not yet moving on server side, the player can just have started to move before casting (CM_MOVE is sent after CM_CASTSPELL)
		long maxMovementMillis = player.getMoveController().isInMove() ? 1000 : 200;
		long movementMillis = Math.min(maxMovementMillis, nowMillis - player.getMoveController().getLastMoveUpdate());
		float distanceTolerance = PositionUtil.calculateMaxCoveredDistance(player, movementMillis);
		if (target.getMoveController().isInMove())
			distanceTolerance += PositionUtil.calculateMaxCoveredDistance(target, nowMillis - target.getMoveController().getLastMoveUpdate());
		return distanceTolerance;
	}

	private boolean isSuspiciousClientHitTime(int clientHitTime, int serverHitTime, int tolerance, Player player) {
		if (clientHitTime >= serverHitTime - tolerance)
			return false;
		if (clientHitTime == 0 && (itemTemplate != null || skillTemplate.getMotion() != null && skillTemplate.getMotion().isInstantSkill()))
			return false; // effects apply immediately (damage too, though visually delayed)
		if (clientHitTime == 0 && player.isInRobotMode() && (player.getLastSkill().isMultiCast() || DataManager.SKILL_CHARGE_DATA.isChargeSkill(player.getLastSkill())))
			return false; // AT sends no hitTime when casting a non-instant skill within the animation time of a previous multiCast or charge skill, like 2640
		return true;
	}

	private List<String> collectUncertaintyFactorsForHitTime(Player player, int toleranceMillis) {
		List<String> uncertainties = new ArrayList<>();
		if (allowAnimationBoostByCastSpeed() && !player.isHitTimeBoosted())
			uncertainties.add("cast speed");
		if (skillTemplate.getAmmoSpeed() != 0)
			uncertainties.add("movement (calculated tolerance: " + toleranceMillis + " ms)");
		if (clientHitTime == 0 && player.isInRobotMode()) // TODO remove once isSuspiciousClientHitTime() identifies all false positives 
			uncertainties.add("Aethertech being weird 🤷‍♂️ (previous skill: " + player.getLastSkill().getSkillId() + ")");
		return uncertainties;
	}

	private void startPenaltySkill() {
		int penaltySkill = skillTemplate.getPenaltySkillId();
		if (penaltySkill == 0)
			return;
		if (getSkillTemplate().shouldPenaltySkillSendMsg()) {
			PenaltySkill penaltySkill1 = SkillEngine.getInstance().getPenaltySkill(effector, penaltySkill, 1);
			if (penaltySkill1 != null) {
				penaltySkill1.useSkill();
			}
		} else {
			SkillEngine.getInstance().applyEffectDirectly(penaltySkill, firstTarget, effector);
		}
	}

	/**
	 * Start casting of skill
	 */
	private void startCast() {
		int targetObjId = firstTarget != null ? firstTarget.getObjectId() : 0;
		boolean needsCast = itemTemplate != null && itemTemplate.isCombatActivated();
		if (skillMethod == SkillMethod.CAST || needsCast) {
			switch (targetType) {
				case 0: // PlayerObjectId as Target
					PacketSendUtility.broadcastPacketAndReceive(effector,
							new SM_CASTSPELL(effector, skillTemplate.getSkillId(), skillLevel, targetType, targetObjId, castDuration,
									castSpeedForAnimationBoostAndChargeSkills, allowAnimationBoostByCastSpeed()));
					if (effector instanceof Npc) {
						if (effector.getAi() instanceof NpcAI npcAI)
							ShoutEventHandler.onCast(npcAI, firstTarget);
					}
					break;

				case 3: // Target not in sight?
					PacketSendUtility.broadcastPacketAndReceive(effector,
							new SM_CASTSPELL(effector, skillTemplate.getSkillId(), skillLevel, targetType, targetObjId, castDuration,
									castSpeedForAnimationBoostAndChargeSkills, allowAnimationBoostByCastSpeed()));
					break;

				case 1: // XYZ as Target
					PacketSendUtility.broadcastPacketAndReceive(effector,
							new SM_CASTSPELL(effector, skillTemplate.getSkillId(), skillLevel, targetType, x, y, z, castDuration,
									castSpeedForAnimationBoostAndChargeSkills, allowAnimationBoostByCastSpeed()));
					break;
			}
			if (effector instanceof Player player)
				player.setNextSkillUse(System.currentTimeMillis() + GSConfig.MIN_SKILL_CAST_INTERVAL_MILLIS);
		} else if (skillMethod == SkillMethod.ITEM && castDuration > 0) {
			PacketSendUtility.broadcastPacketAndReceive(effector, new SM_ITEM_USAGE_ANIMATION(effector.getObjectId(), firstTarget.getObjectId(),
					itemObjectId, itemTemplate.getTemplateId(), castDuration, USE_START));
		}
	}

	public void cancelCast() {
		if (isCancelled)
			return;
		isCancelled = true;
		removeObservers();
	}

	private void cancelCurrentSkillCast() {
		if (!isCancelled && equals(effector.getCastingSkill()))
			effector.getController().cancelCurrentSkill(this, null, null);
	}

	/**
	 * A player's cast fails on an unusable first target, unless it is an area skill, which only loses that target.
	 *
	 * @return True, if the cast was cancelled
	 */
	protected boolean cancelOnUnusableFirstTarget() {
		if (!(effector instanceof Player) || canTargetFirstTarget() || getTargetRangeAttribute() == TargetRangeAttribute.AREA)
			return false;
		effector.getController().cancelCurrentSkill(null, SM_SYSTEM_MESSAGE.STR_SKILL_TARGET_LOST());
		return true;
	}

	/**
	 * Ends a started non-player skill (npc or summon) without a cancel packet when its first target is gone, and the caster drops that target.
	 *
	 * @return True, if the cast was ended
	 */
	private boolean endOnGoneFirstTarget() {
		if (effector instanceof Player || !isFirstTargetGone())
			return false;
		if (effector.getController().abortCast(this) != this)
			return false;
		if (effector.isCasting())
			return true; // another cast took the slot and owns the next decision
		// only clear the shown target if it is still the one this cast aimed at (a scripted cast can aim at another creature)
		if (effector.compareAndSetTarget(firstTarget, null)) {
			if (effector instanceof Npc npc)
				npc.getController().onCastTargetLost(firstTarget, firstTarget);
			else
				effector.getController().onTargetChanged(firstTarget, null);
		}
		if (!effector.isCasting())
			effector.getAi().onGeneralEvent(AIEventType.ATTACK_COMPLETE);
		return true;
	}

	/**
	 * @return True, if the first target despawned or moved so far away that a started non-player skill (npc or summon) must not reach it anymore
	 */
	private boolean isFirstTargetGone() {
		if (firstTarget == null || firstTarget.equals(effector))
			return false;
		Properties properties = skillTemplate.getProperties();
		int range = (properties == null ? 0 : properties.getFirstTargetRange()) + 30;
		return !firstTarget.isSpawned() || !PositionUtil.isInRange(effector, firstTarget, range, false);
	}

	private boolean canTargetFirstTarget() {
		if (firstTarget == null || firstTarget.equals(effector))
			return true;
		if (!firstTarget.isSpawned() || firstTarget.isDead() != skillTemplate.hasResurrectEffect())
			return false;
		return effector.canTarget(firstTarget);
	}

	/**
	 * Apply effects and perform actions specified in skill template
	 */
	protected void endCast() {
		removeObservers();
		if (effector.getCastingSkill() != this || isCancelled)
			return;
		NpcSkillEntry endingNpcSkill = effector instanceof Npc npc ? npc.getGameStats().getLastSkill() : null;
		if (cancelOnUnusableFirstTarget() || endOnGoneFirstTarget() || effector.getCastingSkill() != this || isCancelled)
			return;
		// check if target is out of skill range or other requirements are not met (anymore)
		Properties properties = skillTemplate.getProperties();
		if (properties != null && !properties.endCastValidate(this) || !validateEffectedList() || !preUsageCheck()) {
			effector.getController().cancelCurrentSkill(this, null, effector instanceof Player ? SM_SYSTEM_MESSAGE.STR_SKILL_CANCELED() : null); // clears this cast and sends skill cancel packet
			return;
		}
		if (isInvalidRecall()) {
			effector.getController().cancelCurrentSkill(this, null, null); // the validation already told the caster why the recall failed
			return;
		}
		if (!payCastCosts()) {
			effector.getController().cancelCurrentSkill(this, null, null); // the unpaid cost already told the player what is missing
			return;
		}
		if (!effector.clearCasting(this))
			return;
		try {
			applyCastEnd(endingNpcSkill);
		} finally {
			if (effector instanceof Npc npc)
				if (npc.getAi() instanceof NpcAI npcAI)
					SkillAttackManager.afterUseSkill(npcAI, npcSkillUseState, this);
		}

		if (skillMethod == SkillMethod.CAST) {
			effector.getObserveController().notifyEndSkillCastObservers(this);
		}
		effector.getWorldMapInstance().getInstanceHandler().onEndCastSkill(this);
	}

	/**
	 * Creates and applies the effects of the finished cast and runs the AI end-of-cast hooks.
	 */
	private void applyCastEnd(NpcSkillEntry endingNpcSkill) {
		// Create effects and precalculate result
		int dashStatus = 0;
		int resistCount = 0;
		boolean blockedStance = false;
		final List<Effect> effects = new ArrayList<>();
		if (skillTemplate.getEffects() != null) {
			for (Creature effected : effectedList) {
				// TODO: RI_CHARGEATTACK fix: effect is not applied twice, but its Dash effect inflicts (weapon) damage.
				// Seems like Offi is creating a new "Effect" for each DamageEffect. Last one contains relevant info about spell status etc.
				// Client displays the wrong chat output in these cases. (e.g. RI_CHARGEATTACK displays 2x the spellatkinstant damage)
				Effect effect = new Effect(this, effected);
				effect.initialize();
				if (effected instanceof Player) {
					if (effect.getEffectResult() == EffectResult.CONFLICT)
						blockedStance = true;
				}
				final int worldId = effector.getWorldId();
				final int instanceId = effector.getInstanceId();
				effect.setWorldPosition(worldId, instanceId, x, y, z);
				effects.add(effect);
				if (firstTarget == null || firstTarget.equals(effected))
					dashStatus = effect.getDashStatus().getId();
				if (effect.getAttackStatus() == AttackStatus.RESIST || effect.getAttackStatus() == AttackStatus.DODGE) {
					resistCount++;
				}
			}

			if (resistCount == effectedList.size())
				blockedPenaltySkill = true;

			// a skill placed at a point (example Ice Sheet) takes effect there without creatures around it
			if (effectedList.isEmpty()) {
				if (isPlacedAtPoint()) {
					Effect effect = new Effect(this, null);
					effect.initialize();
					effect.setWorldPosition(effector.getWorldId(), effector.getInstanceId(), x, y, z);
					effects.add(effect);
				}
			}
		}

		boolean setCooldowns = true;
		if (effector instanceof Player playerEffector) {
			if (skillTemplate.isStance() && !blockedStance && skillMethod == SkillMethod.CAST)
				playerEffector.getController().startStance(skillTemplate.getSkillId());
			if (getMultiCastCount() > 0)
				setCooldowns = false;

			// every cast whose first effect lands on a target counts towards the chain state, a skill without chain category ends the current chain.
			// A skill aimed at a point (summoned areas, traps, totems, gates) counts even without creatures around it.
			boolean firstEffectLanded = effects.isEmpty() || effects.stream().anyMatch(e -> e.isInSuccessEffects(1));
			if (skillMethod == SkillMethod.CAST && (!effectedList.isEmpty() || isPlacedAtPoint())) {
				chainSuccess = firstEffectLanded && (Rnd.chance() < skillTemplate.getChainSkillProb() || CustomConfig.SKILL_CHAIN_DISABLE_TRIGGERRATE);
				if (chainSuccess) {
					ChainCondition chainCondition = skillTemplate.getChainCondition();
					playerEffector.getChainSkills().updateChain(chainCondition == null ? "" : chainCondition.getCategory(), hitTime);
				}
			}

			QuestEngine.getInstance().onUseSkill(new QuestEnv(effector.getTarget(), (Player) effector, 0), skillTemplate.getSkillId());
		}

		if (setCooldowns)
			setCooldowns();

		// Use penalty skill (now 100% success)
		if (!blockedPenaltySkill)
			startPenaltySkill();

		if (isHostile() && effector instanceof Player playerEffector) {
			playerEffector.getController().enterCombat(true);
			playerEffector.blockQuitting();
		}
		if (isHostile()) { // blocks the targets once the effects are calculated, even if they're resisted or land later
			for (Effect effect : effects) {
				if (effect.getEffected() instanceof Player effectedPlayer && effectedPlayer != effector)
					effectedPlayer.getHotspot().blockUseForTenSeconds();
			}
		}

		boolean isItemSkill = skillMethod == SkillMethod.ITEM;
		boolean sentCastSpellResultPacket = false;
		// the client must learn the hit time before any HP change reaches it, or it updates the status bar before displaying the hit
		if (isItemSkill)
			sentCastSpellResultPacket = sendCastSpellEnd(dashStatus, effects);

		// item skills apply their effects immediately, hitTime only tells the client when to display the hit
		// a damage skill without hitTime is applied a moment later, so the hit does not land before the client shows the cast
		boolean zeroHitTimeDamage = isZeroHitTimeDamageSkill();
		boolean applyLater = !isItemSkill && !(isInstantSkill() && !zeroHitTimeDamage);
		boolean statesBeforeHit = false;
		if (applyLater) {
			int effectDelay = zeroHitTimeDamage ? HitDelayService.zeroHitTimeDamageSkillDelayMillis() : HitDelayService.skillEffectHitDelayMillis(hitTime);
			// the abnormal states start at the hit time, while the effects are applied earlier
			setStateDelayMillis(effects, HitDelayService.stateDelayMillis(hitTime, effectDelay));
			statesBeforeHit = hitTime < effectDelay;
			ThreadPoolManager.getInstance().schedule(() -> applyEffect(effects), effectDelay);
		} else {
			applyEffect(effects);
		}

		if (skillMethod == SkillMethod.PENALTY || skillMethod == SkillMethod.CAST || isItemSkill) {
			if (!isItemSkill)
				sentCastSpellResultPacket = sendCastSpellEnd(dashStatus, effects);
			if (applyLater && skillMethod == SkillMethod.CAST)
				for (Effect effect : effects)
					EarlyForcedMoveService.schedule(List.of(effect), hitTime, sentCastSpellResultPacket && EarlyForcedMoveService.castResultCarriesPosition(effect));
			if (sentCastSpellResultPacket && skillMethod != SkillMethod.PENALTY && effector instanceof Player player) {
				// animation times must be calculated after applyEffect of instant skills in order to honor speed buffs from this skill
				AnimationTimes animation = DataManager.MOTION_DATA.calculateAnimationTimesAfterLastHit(player, this);
				long nowMillis = System.currentTimeMillis();
				if (animation != null && allowAnimationBoostByCastSpeed()) {
					int latencyToleranceMillis = 50; // animation starts after client receives SM_CASTSPELL_RESULT, so add a few milliseconds
					player.setHitTimeBoost(nowMillis + animation.fullDurationMillis() + latencyToleranceMillis, getCastSpeedForAnimationBoostAndChargeSkills());
				} else {
					player.setHitTimeBoost(0, 0);
				}
				if (animation != null) // Math.max because nextSkillUse set from startCast() must not be undercut
					player.setNextSkillUse(Math.max(player.getNextSkillUse(), nowMillis + animation.lastHitMillis()));
			}
		}
		if (statesBeforeHit)
			startStatesBeforeHit(effects);

		if (skillTemplate.isDeityAvatar() && effector instanceof Player player) {
			AbyssService.announceAbyssSkillUsage(player, skillTemplate.getL10n());
		}

		effector.getAi().onEndUseSkill(skillTemplate, skillLevel);
		if (effector instanceof Npc npc && endingNpcSkill != null)
			endingNpcSkill.fireOnEndCastEvents(npc);
	}

	private void removeObservers() {
		effector.getObserveController().removeObserver(moveListener);
	}

	private void addResistedEffectHateAndNotifyFriends(List<Effect> effects) {
		if (effects == null || effects.isEmpty()) {
			return;
		}
		effects.stream()
				.filter(
						effect -> effect.getTauntHate() >= 0 && (effect.getAttackStatus() == AttackStatus.RESIST || effect.getAttackStatus() == AttackStatus.DODGE))
				.forEach(effect -> {
					effect.getEffected().getAggroList().addHate(effector, 1);
					effect.getEffected().getKnownList()
							.forEachNpc(object -> object.getAi().onCreatureEvent(AIEventType.CREATURE_NEEDS_SUPPORT, effect.getEffected()));
				});
	}

	/**
	 * Sets the delay of the abnormal states of the effects and of their sub effects.
	 */
	private static void setStateDelayMillis(List<Effect> effects, int stateDelayMillis) {
		for (Effect effect : effects) {
			effect.setStateDelayMillis(stateDelayMillis);
			if (effect.getSubEffect() != null)
				effect.getSubEffect().setStateDelayMillis(stateDelayMillis);
		}
	}

	/**
	 * Starts the timed effects before their hit when the states start before the hit is applied, as with a damage skill without hit time. Effects which
	 * end on damage keep starting with the hit.
	 */
	private void startStatesBeforeHit(List<Effect> effects) {
		for (Effect effect : effects) {
			startStateBeforeHit(effect);
			Effect subEffect = effect.getSubEffect();
			if (subEffect != null && !effect.isSubEffectAbortedBySubConditions())
				startStateBeforeHit(subEffect);
		}
	}

	private void startStateBeforeHit(Effect effect) {
		if (effect.getEffected() == null || effect.isToggle() || effect.getSuccessEffects().isEmpty() || endsOnDamage(effect))
			return;
		effect.fixDuration();
		if (effect.getDuration() <= 0)
			return;
		if (hitTime == 0)
			effect.addToEffectedController();
		else
			ThreadPoolManager.getInstance().schedule(effect::addToEffectedController, hitTime);
	}

	/**
	 * @return True if a template of the effect ends it on damage, through observers or a cancel on damage. Those effects are never started before their hit.
	 */
	private static boolean endsOnDamage(Effect effect) {
		for (EffectTemplate template : effect.getSuccessEffects()) {
			if (template instanceof SleepEffect || template instanceof HideEffect || template instanceof RootEffect || template instanceof FearEffect)
				return true;
		}
		return false;
	}

	private void applyEffect(List<Effect> effects) {
		// Apply effects to effected objects
		effects.forEach(Effect::applyEffect);
		if (isHostile() && effector instanceof Player player)
			player.blockQuitting();

		if (isHostile()) {
			for (Effect effect : effects) {
				if (effect.getEffected() instanceof Player effectedPlayer)
					effectedPlayer.getController().enterCombat(false);
			}
		}

		addResistedEffectHateAndNotifyFriends(effects);
	}

	/**
	 * Recall skills (Summon Group Member, example skillId: 3777) validate their target when the cast starts and again when it ends. The caster is
	 * told why it failed.
	 *
	 * @return True, if this is a recall skill whose target may not be recalled
	 */
	private boolean isInvalidRecall() {
		return skillTemplate.hasRecallInstant() && effector instanceof Player caster && !RecallService.validateCast(caster, firstTarget);
	}

	/**
	 * @return True, if this skill is meant to be used against enemies (which is what puts caster and targets into combat)
	 */
	private boolean isHostile() {
		SkillSubType subType = skillTemplate.getSubType();
		return subType == SkillSubType.ATTACK || subType == SkillSubType.DEBUFF;
	}

	private boolean sendCastSpellEnd(int dashStatus, List<Effect> effects) {
		boolean sentCastSpellPacket = false;
		if (itemTemplate != null && !itemTemplate.isCombatActivated()) {
			PacketSendUtility.broadcastPacketAndReceive(effector,
					new SM_ITEM_USAGE_ANIMATION(effector.getObjectId(), firstTarget.getObjectId(), itemObjectId, itemTemplate.getTemplateId(), 0, USE_SUCCESS));
		} else {
			AIEventType et = skillTemplate.getSubType() == SkillSubType.ATTACK ? AIEventType.CREATURE_NEEDS_HELP : null;
			switch (targetType) {
				case 0: // PlayerObjectId as Target
				case 3: // Target not in sight?
					PacketSendUtility.broadcastPacketAndReceive(effector, new SM_CASTSPELL_RESULT(this, effects, hitTime, chainSuccess, dashStatus), et);
					sentCastSpellPacket = true;
					break;
				case 1: // XYZ as Target
					PacketSendUtility.broadcastPacketAndReceive(effector,
							new SM_CASTSPELL_RESULT(this, effects, hitTime, chainSuccess, dashStatus, targetType), et);
					sentCastSpellPacket = true;
					break;
			}
		}
		if (skillMethod == SkillMethod.ITEM && effector instanceof Player player)
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_USE_ITEM(getItemTemplate().getL10n()));
		return sentCastSpellPacket;
	}

	/**
	 * Consumes everything the cast costs: the used item, the skill conditions and the skill actions (mp, dp, items).
	 *
	 * @return False, if any of them could not be paid, in which case the cast must be cancelled
	 */
	private boolean payCastCosts() {
		if (!canPayCastCosts()) // nothing may be paid before it is certain that everything can be paid
			return false;

		// try removing item, if its not possible return to prevent exploits
		if (skillMethod == SkillMethod.ITEM && effector instanceof Player itemUser) {
			Item item = itemUser.getInventory().getItemByObjId(itemObjectId);
			if (item == null)
				return false;
			if (item.getActivationCount() > 1)
				item.setActivationCount(item.getActivationCount() - 1);
			else if (!itemUser.getInventory().decreaseByObjectId(item.getObjectId(), 1, ItemUpdateType.DEC_ITEM_USE))
				return false;
			itemUser.startCooldown(item);
		}

		if (!endCondCheck())
			return false;

		// Perform necessary actions (use mp,dp items etc)
		Actions skillActions = skillTemplate.getActions();
		if (skillActions != null) {
			for (Action action : skillActions.getActions()) {
				if (!action.act(this))
					return false;
			}
		}
		return true;
	}

	/**
	 * Check all conditions before starting cast
	 */
	private boolean preCastCheck(CastState castState) {
		Conditions conditions = skillTemplate.getStartconditions();
		if (conditions == null)
			return true;
		Condition failedCondition = conditions.findFailedCondition(this);
		if (castState == CastState.CAST_START && failedCondition instanceof TargetFlyingCondition && effector instanceof Player player)
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_INVALID_TARGET());
		return failedCondition == null;
	}

	/**
	 * Check all conditions before using skill
	 */
	private boolean preUsageCheck() {
		Conditions skillConditions = skillTemplate.getUseconditions();
		return skillConditions == null || skillConditions.validate(this);
	}

	/**
	 * Pays the conditions the skill costs when it ends (mp, hp, item and stone charges).
	 *
	 * @return False, if one of them could not be paid
	 */
	private boolean endCondCheck() {
		Conditions skillConditions = skillTemplate.getEndConditions();
		return skillConditions == null || skillConditions.validate(this);
	}

	/**
	 * @param value is the changeMpConsumptionValue to set
	 */
	public void setBoostSkillCost(int value) {
		boostSkillCost = value;
	}

	public int getBoostSkillCost() {
		return boostSkillCost;
	}

	public List<Creature> getEffectedList() {
		return effectedList;
	}

	public Creature getEffector() {
		return effector;
	}

	public int getSkillLevel() {
		return skillLevel;
	}

	public int getSkillId() {
		return skillTemplate.getSkillId();
	}

	public StartMovingListener getMoveListener() {
		return moveListener;
	}

	public SkillTemplate getSkillTemplate() {
		return skillTemplate;
	}

	public Creature getFirstTarget() {
		return firstTarget;
	}

	public void setFirstTarget(Creature firstTarget) {
		this.firstTarget = firstTarget;
	}

	/**
	 * @return true or false
	 */
	public boolean isPassive() {
		return skillTemplate.getActivationAttribute() == ActivationAttribute.PASSIVE;
	}

	public boolean isFirstTargetRangeCheck() {
		return firstTargetRangeCheck;
	}

	public FirstTargetAttribute getFirstTargetAttribute() {
		return skillTemplate.getProperties() == null ? null : skillTemplate.getProperties().getFirstTarget();
	}

	public TargetRangeAttribute getTargetRangeAttribute() {
		return skillTemplate.getProperties() == null ? null : skillTemplate.getProperties().getTargetType();
	}

	/**
	 * @return true if the present skill is a non-targeted, non-point AOE skill
	 */
	public boolean isNonTargetAOE() {
		return getFirstTargetAttribute() == FirstTargetAttribute.ME && getTargetRangeAttribute() == TargetRangeAttribute.AREA;
	}

	/**
	 * @return true if the present skill is a targeted AOE skill
	 */
	private boolean isTargetAOE() {
		return getFirstTargetAttribute() == FirstTargetAttribute.TARGET && getTargetRangeAttribute() == TargetRangeAttribute.AREA;
	}

	/**
	 * @return true if the present skill is a self buff includes items (such as scroll buffs)
	 */
	public boolean isSelfBuff() {
		return getFirstTargetAttribute() == FirstTargetAttribute.ME && getTargetRangeAttribute() == TargetRangeAttribute.ONLYONE
				&& skillTemplate.getSubType() == SkillSubType.BUFF && !skillTemplate.isDeityAvatar();
	}

	/**
	 * @return true if the present skill has self as first target
	 */
	public boolean isFirstTargetSelf() {
		return getFirstTargetAttribute() == FirstTargetAttribute.ME;
	}

	/**
	 * @return true if the present skill is a Point skill
	 */
	public boolean isPointSkill() {
		return getFirstTargetAttribute() == FirstTargetAttribute.POINT;
	}

	public void setFirstTargetRangeCheck(boolean firstTargetRangeCheck) {
		this.firstTargetRangeCheck = firstTargetRangeCheck;
	}

	public ItemTemplate getItemTemplate() {
		return itemTemplate;
	}

	public void setItemObjectId(int id) {
		this.itemObjectId = id;
	}

	public int getItemObjectId() {
		return itemObjectId;
	}

	public void setTargetType(int targetType, float x, float y, float z) {
		this.targetType = targetType;
		this.x = x;
		this.y = y;
		this.z = z;
	}

	/**
	 * Calculated position after skill
	 */
	public void setTargetPosition(float x, float y, float z, byte h) {
		this.x = x;
		this.y = y;
		this.z = z;
		this.h = h;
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

	public final byte getH() {
		return h;
	}

	protected void setCastStartTime(long castStartTime) {
		this.castStartTime = castStartTime;
	}

	public void setClientHitTime(int time) {
		this.clientHitTime = time;
	}

	public int getHitTime() {
		return hitTime;
	}

	protected void setCastSpeedForAnimationBoostAndChargeSkills(float castSpeedForAnimationBoostAndChargeSkills) {
		this.castSpeedForAnimationBoostAndChargeSkills = castSpeedForAnimationBoostAndChargeSkills;
	}

	public float getCastSpeedForAnimationBoostAndChargeSkills() {
		return castSpeedForAnimationBoostAndChargeSkills;
	}

	/**
	 * The game client allows to boost the animation time of a skill via cast speed:<br>
	 * - only half of the {@link #castSpeedForAnimationBoostAndChargeSkills cast speed boost} is considered and only if this boost exceeds the attack speed boost
	 * - animation time considers the current cast speed boost<br>
	 * - hit time considers cast speed boost of the previously cast skill
	 * - hit time will only be boosted if the current skill if cast before the animation of the previous skill finishes<br>
	 */
	public boolean allowAnimationBoostByCastSpeed() {
		return skillTemplate.isApplyCastingTimeBonus();
	}

	private boolean isCastDurationAffectedByCastSpeed() {
		return skillMethod == SkillMethod.CAST && skillTemplate.isApplyCastingTimeBonus();
	}

	/**
	 * @return True if starting this cast uses up the current chain, either as a follow-up skill or by restarting its own exhausted repetition.
	 */
	public boolean isChainResetOnCastStart() {
		return chainResetOnCastStart;
	}

	public void setChainResetOnCastStart(boolean chainResetOnCastStart) {
		this.chainResetOnCastStart = chainResetOnCastStart;
	}

	public SkillMethod getSkillMethod() {
		return this.skillMethod;
	}

	/**
	 * @return True if this skill is aimed at a point and places its effect there (summoned areas, traps, totems, gates), instead of hitting the
	 * creatures around it.
	 */
	private boolean isPlacedAtPoint() {
		return skillTemplate.getProperties().getFirstTarget() == FirstTargetAttribute.POINT
				&& skillTemplate.getProperties().getTargetType() == TargetRangeAttribute.POINT;
	}

	public int getMultiCastCount() {
		return skillTemplate.isMultiCast() && effector instanceof Player p ? p.getChainSkills().getCurrentChainCount(skillTemplate.getChainCondition().getCategory()) : 0;
	}

	public long getCastStartTime() {
		return castStartTime;
	}

	/**
	 * @return True, if this cast deals physical or magical damage without a hit time, so its effects are applied after a short delay. Item, passive,
	 *         provoked and penalty skills are never delayed.
	 */
	private boolean isZeroHitTimeDamageSkill() {
		return hitTime == 0 && skillMethod == SkillMethod.CAST && skillTemplate.hasAnyEffect(EffectType.SKILLATTACKINSTANT, EffectType.SKILLATKDRAININSTANT,
			EffectType.SPELLATTACKINSTANT, EffectType.SPELLATKDRAININSTANT, EffectType.NOREDUCESPELLATKINSTANT, EffectType.DELAYEDSPELLATTACKINSTANT,
			EffectType.PROCATKINSTANT, EffectType.SPELLATTACK, EffectType.SPELLATKDRAIN);
	}

	public boolean isInstantSkill() {
		return hitTime == 0 || skillTemplate.getMotion() != null && skillTemplate.getMotion().isInstantSkill();
	}
}
