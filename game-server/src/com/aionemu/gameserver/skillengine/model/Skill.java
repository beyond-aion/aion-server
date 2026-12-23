package com.aionemu.gameserver.skillengine.model;

import static com.aionemu.gameserver.model.items.ItemUseAnimation.*;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.ai.AISubState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.ai.handler.ShoutEventHandler;
import com.aionemu.gameserver.ai.manager.SkillAttackManager;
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
import com.aionemu.gameserver.model.gameobjects.Summon;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.skill.NpcSkillEntry;
import com.aionemu.gameserver.model.stats.container.StatEnum;
import com.aionemu.gameserver.model.templates.item.ItemTemplate;
import com.aionemu.gameserver.model.templates.npc.NpcTemplate;
import com.aionemu.gameserver.network.aion.serverpackets.SM_CASTSPELL;
import com.aionemu.gameserver.network.aion.serverpackets.SM_CASTSPELL_RESULT;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ITEM_USAGE_ANIMATION;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.questEngine.QuestEngine;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.services.RecallService;
import com.aionemu.gameserver.services.abyss.AbyssService;
import com.aionemu.gameserver.services.item.ItemPacketService.ItemUpdateType;
import com.aionemu.gameserver.skillengine.SkillEngine;
import com.aionemu.gameserver.skillengine.action.Action;
import com.aionemu.gameserver.skillengine.action.Actions;
import com.aionemu.gameserver.skillengine.condition.*;
import com.aionemu.gameserver.skillengine.effect.AbnormalState;
import com.aionemu.gameserver.skillengine.properties.FirstTargetAttribute;
import com.aionemu.gameserver.skillengine.properties.Properties;
import com.aionemu.gameserver.skillengine.properties.Properties.CastState;
import com.aionemu.gameserver.skillengine.properties.TargetRangeAttribute;
import com.aionemu.gameserver.skillengine.properties.TargetRelationAttribute;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.utils.audit.MotionAudit;

/**
 * @author ATracer, Wakizashi, Neon
 */
public class Skill {

	private static final Logger log = LoggerFactory.getLogger(Skill.class);
	private static final int HIT_TIME_CAP_AUDIT_THRESHOLD_MILLIS = 20;
	/** Positions behind the flight of a summon's projectile may be stale, like a player's */
	private static final int CLIENT_CONTROLLED_NPC_HIT_TIME_TOLERANCE_MILLIS = 200;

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
	private CastTargetType targetType = CastTargetType.TARGET;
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
	private boolean clientHitTimeReported;
	private int hitTime; // time when effect is applied
	private float castSpeedForAnimationBoostAndChargeSkills; // cast speed can boost the animation time of the current skill and the hit time of the following skill
	private long castStartTime;
	private boolean chainResetOnCastStart;
	private int hate;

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

		if (targetType == CastTargetType.TARGET && effectedList.isEmpty()) { // target selected but no target will be hit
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

		// notify skill use observers
		if (skillMethod == SkillMethod.CAST || skillMethod == SkillMethod.ITEM)
			effector.getObserveController().notifyStartSkillCastObservers(this);

		// start casting
		effector.setCasting(this);

		// send packets to start casting
		if (skillMethod == SkillMethod.CAST || skillMethod == SkillMethod.ITEM) {
			castStartTime = System.currentTimeMillis();
			startCast();
			if (effector instanceof Npc)
				effector.getAi().setSubStateIfNot(AISubState.CAST);
		}

		if (effector instanceof Player && (skillMethod == SkillMethod.CAST || skillMethod == SkillMethod.ITEM))
			moveListener.ignoreMovesUntil(castStartTime + MOVE_CANCEL_GRACE_MILLIS);
		effector.getObserveController().attach(moveListener);

		if (effector instanceof Npc npc) {
			NpcSkillEntry currentNpcSkillEntry = npc.getGameStats().getLastSkill();
			if (currentNpcSkillEntry != null) {
				npc.setSkillCoolDown(currentNpcSkillEntry.getSkillId(), System.currentTimeMillis() + currentNpcSkillEntry.getTemplate().getCooldown());
				npc.getGameStats().setNextSkillDelay(currentNpcSkillEntry.getNextSkillTime());
			} else {
				npc.getGameStats().setNextSkillDelay(-1);
			}
		}
		effector.getAi().onStartUseSkill(skillTemplate, skillLevel);
		// Unlike retail, which also finishes NPC casts of up to 100 ms at once, only casts without a cast time skip the timer: a scripted cast
		// finished at once can end inside the spawn of its NPC, before any player knows it. Only two NPC skills cast that briefly, the difference
		// cannot be seen.
		if (skillTemplate.isCharge()) {
			ThreadPoolManager.getInstance().schedule(this::cancelCurrentSkillCast, castDuration);
		} else if (castDuration > 0) {
			ThreadPoolManager.getInstance().schedule(this::endCast, castDuration);
		} else {
			endCast();
		}
		return true;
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
		if (effector instanceof Npc) {
			castDuration = calculateCastDuration();
			castSpeedForAnimationBoostAndChargeSkills = 1f;
		} else if (skillTemplate.isCharge()) {
			castDuration = calculateChargeCastDuration();
			castSpeedForAnimationBoostAndChargeSkills = (float) castDuration / baseCastDuration;
		} else {
			castDuration = calculateCastDuration();
			// the same stats that shorten the cast shorten the animation
			castSpeedForAnimationBoostAndChargeSkills = calculateMagicalCastDuration(1000) / 1000f;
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
			case MAGICAL -> isCastDurationAffectedByCastSpeed() ? (float) calculateMagicalCastDuration(baseCastDuration) / baseCastDuration : 1f;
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
		return calculateMagicalCastDuration(baseCastDuration);
	}

	private int calculateMagicalCastDuration(int baseDuration) {
		int baseDurationCap = Math.round(baseDuration * 0.25f);
		//casting time stats cap 75%
		int castDuration = Math.max(effector.getGameStats().getPositiveReverseStat(StatEnum.BOOST_CASTING_TIME, baseDuration), baseDurationCap);
		int boostValue = effector.getGameStats().getPositiveReverseStat(StatEnum.BOOST_CASTING_TIME_SKILL, baseDuration);
		StatEnum skillCastBoostStat = getSkillCastBoostStat();
		if (skillCastBoostStat != null)
			boostValue = effector.getGameStats().getPositiveReverseStat(skillCastBoostStat, boostValue);

		int buffDelta = baseDuration - boostValue;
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
		if (skillMethod == SkillMethod.CAST && (effector instanceof Npc || effector instanceof Summon)) {
			if (clientHitTimeReported)
				validateClientControlledNpcHitTime();
			else if (effector instanceof Npc npc) // unless the client controls the NPC, nothing reports its hit, so it comes from its own model
				hitTime = DataManager.MOTION_DATA.calculateNpcHitTime(npc, this) + calculateFlightMillis();
			return;
		}
		if (!checkAnimation || !(effector instanceof Player player) || skillMethod != SkillMethod.CAST && skillMethod != SkillMethod.ITEM)
			return;

		boolean hitTimeBoosted = player.isHitTimeBoostedOnClient(System.currentTimeMillis());
		float animationTimeUntilFirstHit = DataManager.MOTION_DATA.calculateAnimationTimeUntilFirstHit(player, this, hitTimeBoosted);
		float maxAnimationTime = DataManager.MOTION_DATA.calculateMaxAnimationTime(player, this);
		int toleranceMillis = 1;
		int loggedDistance = -1, loggedFlightMillis = 0;
		if (skillTemplate.getAmmoSpeed() != 0) {
			// the client adds the flight over the distance at the moment it sends the cast, not at the release, so a run during the animation does not
			// change it; the tolerance covers how far both may have moved since the positions known here
			float distance = (float) PositionUtil.getDistance(player, firstTarget);
			float distanceTolerance = getDistanceTolerance(player, firstTarget);
			float ammoTime = Math.max(0, distance / skillTemplate.getAmmoSpeed() * 1000);
			toleranceMillis += Math.max(0, (int) Math.ceil(distanceTolerance / skillTemplate.getAmmoSpeed() * 1000));
			animationTimeUntilFirstHit += ammoTime;
			if (maxAnimationTime > 0)
				maxAnimationTime += ammoTime;
			loggedDistance = Math.round(distance);
			loggedFlightMillis = Math.round(ammoTime);
		}
		String context = " (motion: " + (skillTemplate.getMotion() == null ? "none" : skillTemplate.getMotion().getName())
			+ (loggedDistance < 0 ? "" : ", target at " + loggedDistance + "m, flight: " + loggedFlightMillis + " ms") + ")";

		int motionDelay = skillTemplate.getMotion() == null ? 0 : skillTemplate.getMotion().getDelay();
		int serverHitTime = motionDelay + Math.round(animationTimeUntilFirstHit);
		// Stricter than retail: the retail server takes the client's hit time as it is, with no floor and only a 20 s cap. If the audit shows
		// honest hit times raised here (outside of known uncertainty factors), drop the floor and keep only the cap.
		if (clientHitTime < serverHitTime - toleranceMillis) {
			hitTime = serverHitTime - toleranceMillis;
			if (isSuspiciousClientHitTime(clientHitTime, serverHitTime, toleranceMillis) && !DataManager.MOTION_DATA.isUnarmedWithoutAnimation(player, this)) {
				List<String> uncertainties = collectUncertaintyFactorsForHitTime(hitTimeBoosted, toleranceMillis);
				String uncertaintyFactors = uncertainties.isEmpty() ? "" : " Uncertainty factors: " + String.join(", ", uncertainties);
				MotionAudit.log(player, "hit time %d for skill %d is earlier than its animation can hit, raised to %d%s.%s".formatted(clientHitTime,
					getSkillId(), hitTime, context, uncertaintyFactors));
			}
		} else if (maxAnimationTime > 0) {
			// an effect cannot land after the animation is over, so a hit time above it delays damage or crowd control at will
			// Stricter than retail: the retail server only caps the hit time at 20 s. If honest hit times get capped here, fall back to that cap.
			int maxHitTime = motionDelay + Math.round(maxAnimationTime) + toleranceMillis;
			if (clientHitTime > maxHitTime) {
				hitTime = maxHitTime;
				if (clientHitTime - maxHitTime > HIT_TIME_CAP_AUDIT_THRESHOLD_MILLIS)
					MotionAudit.log(player, "hit time %d for skill %d lands past the end of its animation, capped at %d%s".formatted(clientHitTime,
						getSkillId(), maxHitTime, context));
			}
		}
	}

	/**
	 * A summon or mercenary skill lands at the hit time its client reports, which may neither come before the hit point of the animation on the NPC's
	 * model, so damage and crowd control cannot land at once, nor run past the animation, so they cannot be held back at will.
	 */
	private void validateClientControlledNpcHitTime() {
		NpcTemplate template = (NpcTemplate) effector.getObjectTemplate();
		int flightMillis = calculateFlightMillis();
		// Stricter than retail: the retail server takes summon and mercenary skill hit times as sent, so a modified client can make them land at once.
		// If the audit shows honest summons raised here, drop this floor.
		boolean instant = skillTemplate.getMotion() != null && skillTemplate.getMotion().isInstantSkill(); // the client reports zero for these
		if (!instant) {
			int minHitTime = DataManager.MOTION_DATA.calculateClientControlledNpcMinHitTime(effector, template, this) + flightMillis;
			if (hitTime < minHitTime - CLIENT_CONTROLLED_NPC_HIT_TIME_TOLERANCE_MILLIS) {
				if (effector instanceof Summon summon)
					MotionAudit.log(summon.getMaster(), "sent hit time %d for skill %d of %s, which is earlier than its animation can hit, raised to %d"
						.formatted(hitTime, getSkillId(), summon.getName(), minHitTime));
				hitTime = minHitTime;
				return;
			}
		}
		// Stricter than retail: the retail server only caps summon and mercenary skill hit times at 20 s. If the audit shows honest summons capped
		// here, fall back to that cap.
		int maxHitTime = DataManager.MOTION_DATA.calculateClientControlledNpcMaxHitTime(effector, template, this)
			+ CLIENT_CONTROLLED_NPC_HIT_TIME_TOLERANCE_MILLIS + flightMillis;
		if (hitTime <= maxHitTime)
			return;
		if (effector instanceof Summon summon)
			MotionAudit.log(summon.getMaster(), "sent hit time %d for skill %d of %s, which lands past the end of its animation, capped at %d".formatted(hitTime,
				getSkillId(), summon.getName(), maxHitTime));
		hitTime = maxHitTime;
	}

	/**
	 * @return Milliseconds the skill's projectile flies from the effector to its first target, zero if it has none
	 */
	private int calculateFlightMillis() {
		if (skillTemplate.getAmmoSpeed() == 0 || firstTarget == null || firstTarget == effector)
			return 0;
		return PositionUtil.calculateFlightMillis(effector, firstTarget, skillTemplate.getAmmoSpeed());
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

	private boolean isSuspiciousClientHitTime(int clientHitTime, int serverHitTime, int tolerance) {
		if (clientHitTime >= serverHitTime - tolerance)
			return false;
		if (clientHitTime == 0 && (itemTemplate != null || skillTemplate.getMotion() != null && skillTemplate.getMotion().isInstantSkill()))
			return false; // effects apply immediately (damage too, though visually delayed)
		return true;
	}

	private List<String> collectUncertaintyFactorsForHitTime(boolean hitTimeBoosted, int toleranceMillis) {
		List<String> uncertainties = new ArrayList<>();
		if (allowAnimationBoostByCastSpeed() && !hitTimeBoosted)
			uncertainties.add("cast speed");
		if (skillTemplate.getAmmoSpeed() != 0)
			uncertainties.add("movement (calculated tolerance: " + toleranceMillis + " ms)");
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
				case TARGET:
					PacketSendUtility.broadcastPacketAndReceive(effector,
						new SM_CASTSPELL(effector, skillTemplate.getSkillId(), skillLevel, targetType, targetObjId, castDuration,
							castSpeedForAnimationBoostAndChargeSkills, allowAnimationBoostByCastSpeed()));
					if (effector instanceof Npc) {
						ShoutEventHandler.onCast((NpcAI) effector.getAi(), firstTarget);
					}
					break;
				case PARTY_MEMBER_OUT_OF_SIGHT:
					PacketSendUtility.broadcastPacketAndReceive(effector,
						new SM_CASTSPELL(effector, skillTemplate.getSkillId(), skillLevel, targetType, targetObjId, castDuration,
							castSpeedForAnimationBoostAndChargeSkills, allowAnimationBoostByCastSpeed()));
					break;
				case POINT:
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
			effector.getController().cancelCurrentSkill(null, null);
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
		effector.getController().abortCast();
		effector.setTarget(null);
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
		if (!effector.isCasting() || isCancelled)
			return;
		if (cancelOnUnusableFirstTarget() || endOnGoneFirstTarget())
			return;
		// check if target is out of skill range or other requirements are not met (anymore)
		Properties properties = skillTemplate.getProperties();
		if (properties != null && !properties.endCastValidate(this) || !validateEffectedList() || !preUsageCheck()) {
			effector.getController().cancelCurrentSkill(null); // calls effector.setCasting(null) and sends skill cancel packet
			return;
		}
		if (isInvalidRecall()) {
			effector.getController().cancelCurrentSkill(null, null); // the validation already told the caster why the recall failed
			return;
		}
		if (!payCastCosts()) {
			effector.getController().cancelCurrentSkill(null, null); // the unpaid cost already told the player what is missing
			return;
		}
		effector.setCasting(null);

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
		boolean sendsCastSpellResult = skillMethod == SkillMethod.PENALTY || skillMethod == SkillMethod.CAST || isItemSkill;
		// the client must learn the hit time before any HP change reaches it, or it updates the status bar before displaying the hit
		boolean sentCastSpellResultPacket = sendsCastSpellResult && sendCastSpellEnd(dashStatus, effects);

		// instant and item skills apply their effects immediately, hitTime only tells the client when to display the hit
		if (isInstantSkill() || isItemSkill)
			applyEffect(effects);
		else
			ThreadPoolManager.getInstance().schedule(() -> applyEffect(effects), hitTime);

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
			if (animation != null) { // never shortens the hold, so nextSkillUse set from startCast() is not undercut
				// the client holds both the next skill and the next auto attack until the last hit point of the animation
				// Stricter than retail: the retail server gates both on the first hit point (the lowest over the motion ids), the client itself waits
				// for the last one (skill) and for the end of the animation (auto attack). If the motion audit shows SKILL_TOO_EARLY or
				// AUTO_ATTACK_BEFORE_SKILL for honest players, switch both to the first hit point (times.getMinTime() in calculateAnimationTimesAfterLastHit).
				player.holdActionsUntil(nowMillis + animation.lastHitMillis());
			} else if (skillMethod == SkillMethod.CAST) {
				player.holdActionsUntil(nowMillis + DataManager.MOTION_DATA.calculateMissingMotionMillis(player, this));
			}
			MotionAudit.recordCast(player, getSkillId(), castDuration, clientHitTime, hitTime, player.getNextSkillUse() - nowMillis,
				player.getNextAttackUse() - nowMillis);
		}

		if (skillTemplate.isDeityAvatar() && effector instanceof Player player) {
			AbyssService.announceAbyssSkillUsage(player, skillTemplate.getL10n());
		}

		effector.getAi().onEndUseSkill(skillTemplate, skillLevel);
		if (effector instanceof Npc npc) {
			NpcSkillEntry lastSkill = npc.getGameStats().getLastSkill();
			if (lastSkill != null)
				lastSkill.fireOnEndCastEvents(npc);

			if (skillMethod == SkillMethod.CAST)
				npc.getGameStats().onSkillEnd(DataManager.MOTION_DATA.calculateNpcSkillRecoveryMillis(npc, this));
			SkillAttackManager.afterUseSkill((NpcAI) npc.getAi());
		}

		if (skillMethod == SkillMethod.CAST) {
			effector.getObserveController().notifyEndSkillCastObservers(this);
		}
		effector.getWorldMapInstance().getInstanceHandler().onEndCastSkill(this);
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

	private void applyEffect(List<Effect> effects) {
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
			// a party member out of sight is sent as the target
			CastTargetType resultTargetType = targetType == CastTargetType.POINT ? CastTargetType.POINT : CastTargetType.TARGET;
			PacketSendUtility.broadcastPacketAndReceive(effector, new SM_CASTSPELL_RESULT(this, effects, hitTime, chainSuccess, dashStatus, resultTargetType),
				et);
			sentCastSpellPacket = true;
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
	 * @param value
	 *          is the changeMpConsumptionValue to set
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

	public void setTargetType(CastTargetType targetType, float x, float y, float z) {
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
		this.clientHitTimeReported = true;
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
	 *         creatures around it.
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

	public boolean isInstantSkill() {
		return hitTime == 0 || skillTemplate.getMotion() != null && skillTemplate.getMotion().isInstantSkill();
	}

	public int getHate() {
		return hate;
	}

	public void setHate(int hate) {
		this.hate = hate;
	}
}
