package com.aionemu.gameserver.ai.manager;

import java.util.Collections;
import java.util.List;

import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.AiLogCategory;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.AISubState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.state.NpcUseSkillState;
import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.controllers.attack.AggroTarget;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.skill.NpcSkillEntry;
import com.aionemu.gameserver.model.skill.NpcSkillList;
import com.aionemu.gameserver.model.templates.npcskill.NpcSkillTargetAttribute;
import com.aionemu.gameserver.model.templates.npcskill.NpcSkillTemplate;
import com.aionemu.gameserver.skillengine.effect.AbnormalState;
import com.aionemu.gameserver.skillengine.model.Skill;
import com.aionemu.gameserver.skillengine.model.SkillTemplate;
import com.aionemu.gameserver.skillengine.model.SkillType;
import com.aionemu.gameserver.skillengine.properties.FirstTargetAttribute;
import com.aionemu.gameserver.skillengine.properties.Properties;
import com.aionemu.gameserver.skillengine.properties.TargetRangeAttribute;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * @author ATracer, Yeats
 */
public class SkillAttackManager {

	/** The NPC decides again this long after a refused skill. */
	private static final long REFUSED_SKILL_DECISION_DELAY_MS = 100;

	/** The cooldown of an NPC skill whose NPC skill template has none. */
	public static final long FALLBACK_SKILL_COOLDOWN_MS = 10000;

	public static void performAttack(NpcAI npcAI) {
		if (!npcAI.isInState(AIState.FIGHT))
			return;
		if (npcAI.getOwner().getObjectTemplate().getAttackRange() == 0) {
			if (npcAI.getOwner().getChaseTarget() != null
				&& !PositionUtil.isInRange(npcAI.getOwner(), npcAI.getOwner().getChaseTarget(), npcAI.getOwner().getAggroRange())) {
				npcAI.getOwner().getController().abortCast();
				npcAI.onGeneralEvent(AIEventType.TARGET_TOOFAR);
				return;
			}
		}
		if (npcAI.beginSkillUse(skillIdToUse(npcAI)))
			skillAction(npcAI);
	}

	/** The skill the NPC decided on (its last chosen skill), or 0 if none is set yet. */
	private static int skillIdToUse(NpcAI npcAI) {
		NpcSkillEntry skill = npcAI.getOwner().getGameStats().getLastSkill();
		return skill == null ? 0 : skill.getSkillId();
	}

	protected static void skillAction(NpcAI npcAI) {
		if (!npcAI.isUsingSkill()) {
			if (npcAI.getSubState() == AISubState.NONE && npcAI.getState() == AIState.FIGHT) // cast was interrupted, so resume attacking
				npcAI.think();
			return;
		}
		Npc owner = npcAI.getOwner();
		VisibleObject target = owner.getChaseTarget();
		NpcSkillEntry skill = owner.getGameStats().getLastSkill();
		if (!(target instanceof Creature) || ((Creature) target).isDead() || skill == null) {
			boolean targetInvalid = !(target instanceof Creature targetCreature) || targetCreature.isDead();
			npcAI.endSkillUse();
			if (targetInvalid)
				npcAI.giveUpInvalidTarget();
			else
				npcAI.giveUpTarget();
			return;
		}
		if (owner.getObjectTemplate().getAttackRange() == 0 && !PositionUtil.isInRange(owner, target, owner.getAggroRange())) {
			owner.getController().abortCast();
			npcAI.onGeneralEvent(AIEventType.TARGET_TOOFAR);
			return;
		}
		SkillTemplate template = skill.getSkillTemplate();
		NpcUseSkillState skillUseState = npcAI.currentSkillUseState();
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, AiLogCategory.SKILL, "Using skill " + skill.getSkillId() + " level: " + skill.getSkillLevel() + " duration: " + template.getDuration());
		}
		if (cantUseSkill(skill, owner)) {
			afterUseSkill(npcAI, skillUseState);
		} else {
			// skillTargetOf returns the NPC itself for a first target ME, so the shown target becomes the NPC itself; the enemy it fights stays its combat target (Npc.getCombatTarget)
			VisibleObject newTarget = skillTargetOf(owner, skill);
			if (newTarget != null) {
				if (aimsAtSecondaryEnemy(skill))
					owner.getController().showSkillTarget(newTarget);
				else
					owner.setTarget(newTarget);
			}
			boolean success = npcAI.isInState(AIState.FIGHT) && owner.getController().useSkill(skill.getSkillId(), skill.getSkillLevel());
			if (!success) {
				if (!npcAI.endSkillUse(skillUseState))
					return; // this decision's state was replaced by a newer cast
				owner.setSkillCoolDown(skill.getSkillId(), System.currentTimeMillis() + skill.getSkillTemplate().getDuration() + cooldownOf(skill));
				npcAI.requestCombatActionNotBefore(System.currentTimeMillis() + REFUSED_SKILL_DECISION_DELAY_MS);
			}
		}
	}

	public static boolean cantUseSkill(NpcSkillEntry skill, Creature owner) {
		return owner.isTransformed() && owner.getTransformModel().cantUseSkills()
			|| owner.getEffectController().isInAnyAbnormalStateOrPending(AbnormalState.CANT_ATTACK_STATE)
			|| owner.getEffectController().isAbnormalSet(AbnormalState.SILENCE) && skill.getSkillTemplate().getType() == SkillType.MAGICAL
			|| owner.getEffectController().isAbnormalSet(AbnormalState.BIND) && skill.getSkillTemplate().getType() == SkillType.PHYSICAL;
	}

	public static void afterUseSkill(NpcAI npcAI, NpcUseSkillState expectedState) {
		afterUseSkill(npcAI, expectedState, null);
	}

	public static void afterUseSkill(NpcAI npcAI, NpcUseSkillState expectedState, Skill expectedSkill) {
		if (!npcAI.finishSkillUse(expectedState, expectedSkill)) {
			// a state change removed this skill use before its cast ended; the fight that may have started meanwhile still needs its next decision
			if (expectedState != null && !npcAI.isUsingSkill())
				npcAI.requestCombatAction();
			return;
		}
		npcAI.onGeneralEvent(AIEventType.ATTACK_COMPLETE);
	}

	public static NpcSkillEntry chooseNextSkill(NpcAI npcAI) {
		if (npcAI.isUsingSkill()) {
			return null;
		}

		Npc owner = npcAI.getOwner();

		NpcSkillEntry queuedSkill = owner.getNextQueuedSkill();
		if (queuedSkill != null && queuedSkill.getNextSkillTime() == 0 && isReady(owner, queuedSkill)) {
			NpcSkillEntry usable = getNpcSkillEntryIfNotTooFarAway(owner, queuedSkill);
			if (usable != null)
				return usable;
		}

		if (((System.currentTimeMillis() - owner.getGameStats().getFightStartingTime()) > owner.getGameStats().getInitialSkillDelay())
			&& owner.getGameStats().canUseNextSkill()) {
			if (queuedSkill != null && isReady(owner, queuedSkill)) {
				NpcSkillEntry usable = getNpcSkillEntryIfNotTooFarAway(owner, queuedSkill);
				if (usable != null)
					return usable;
			}

			NpcSkillList skillList = owner.getSkillList();
			if (skillList.isEmpty()) {
				return null;
			}

			NpcSkillEntry lastSkill = owner.getGameStats().getLastSkill();
			if (lastSkill != null && lastSkill.hasChain() && lastSkill.canUseNextChain(owner)) {
				List<NpcSkillEntry> chainSkillsSortedByPrio = skillList.getChainSkillsSortedByPriority(lastSkill);
				if (chainSkillsSortedByPrio.size() > 1 && chainSkillsSortedByPrio.getFirst().getPriority() == 0) // all skills have the default priority
					Collections.shuffle(chainSkillsSortedByPrio);
				for (NpcSkillEntry entry : chainSkillsSortedByPrio) {
					if (isReady(owner, entry)) {
						NpcSkillEntry usable = getNpcSkillEntryIfNotTooFarAway(owner, entry);
						if (usable != null)
							return usable;
					}
				}
			}

			for (int priority : skillList.getPriorities()) {
				List<NpcSkillEntry> skillsByPriority = skillList.getSkillsSortedByPriority(priority);
				if (skillsByPriority.size() > 1)
					Collections.shuffle(skillsByPriority);
				for (NpcSkillEntry entry : skillsByPriority) {
					if (entry.getChainId() == 0 && isReady(owner, entry)) {
						NpcSkillEntry usable = getNpcSkillEntryIfNotTooFarAway(owner, entry);
						if (usable != null)
							return usable;
					}
				}
			}
		}
		return null;
	}

	// TODO if the NPC can see its target, it should move towards it instead of skipping the skill
	private static NpcSkillEntry getNpcSkillEntryIfNotTooFarAway(Npc owner, NpcSkillEntry entry) {
		if (targetTooFar(owner, entry)) {
			owner.getGameStats().setNextSkillDelay(5000);
			return null;
		}
		return entry;
	}

	private static boolean isChainFollowerOfLastSkill(Npc owner, int skillId, int chainId) {
		NpcSkillEntry lastSkill = owner.getGameStats().getLastSkill();
		return chainId != 0 && lastSkill != null && lastSkill.getSkillId() == skillId;
	}

	// check for bind/silence/fear/stun etc debuffs on npc
	private static boolean isReady(Npc owner, NpcSkillEntry entry) {
		if (owner.isDeadOrDoomed())
			return false;
		if (cantUseSkill(entry, owner))
			return false;
		if (!isChainFollowerOfLastSkill(owner, entry.getSkillId(), entry.getChainId()) && owner.getSkillCoolDown(entry.getSkillId()) > System.currentTimeMillis())
			return false;
		if (!entry.isReady(owner.getLifeStats().getHpPercentage(), System.currentTimeMillis() - owner.getGameStats().getFightStartingTime()))
			return false;
		return entry.conditionReady(owner);
	}

	/**
	 * A skill aimed at an enemy other than the main one (second or third most hated, or a random enemy). Such a skill only changes the shown target; the
	 * enemy the NPC fights stays its combat target.
	 */
	private static boolean aimsAtSecondaryEnemy(NpcSkillEntry entry) {
		NpcSkillTemplate temp = entry.getTemplate();
		if (temp == null)
			return false;
		return switch (temp.getTarget()) {
			case SECOND_MOST_HATED, THIRD_MOST_HATED, RANDOM, RANDOM_EXCEPT_CURRENT_TARGET -> true;
			default -> false;
		};
	}

	/** The creature the skill will be aimed at: the NPC itself for a first target ME, otherwise the target of the NPC skill target rule, or null if none is found. */
	private static VisibleObject skillTargetOf(Npc owner, NpcSkillEntry entry) {
		SkillTemplate template = entry.getSkillTemplate();
		if (template.getProperties().getFirstTarget() == FirstTargetAttribute.ME)
			return owner;
		NpcSkillTemplate temp = entry.getTemplate();
		int range = template.getProperties().getFirstTargetRange() == 0 ? Integer.MAX_VALUE : template.getProperties().getFirstTargetRange();
		return switch (temp.getTarget()) {
			case FRIEND -> owner.getKnownList().findObject(o -> o.isVisible() && o.get() instanceof Npc npc && !npc.isDeadOrDoomed() && !owner.isEnemy(npc)
					&& PositionUtil.isInRange(owner, npc, range, false) && GeoService.getInstance().canSee(owner, npc));
			case ME -> owner;
			case MOST_HATED -> owner.getAggroList().getTarget(AggroTarget.MOST_HATED);
			case SECOND_MOST_HATED -> owner.getAggroList().getTarget(AggroTarget.SECOND_MOST_HATED);
			case THIRD_MOST_HATED -> owner.getAggroList().getTarget(AggroTarget.THIRD_MOST_HATED);
			case RANDOM -> owner.getAggroList().getTarget(AggroTarget.RANDOM, range);
			case RANDOM_EXCEPT_CURRENT_TARGET -> owner.getAggroList().getTarget(AggroTarget.RANDOM_EXCEPT_CURRENT_TARGET, range);
			// no own target rule: the skill needs a target, so it is aimed at the enemy and the shown target changes to it
			case NONE -> owner.getChaseTarget();
		};
	}

	public static long cooldownOf(NpcSkillEntry skill) {
		long cooldown = skill.getTemplate() == null ? 0 : skill.getTemplate().getCooldown();
		return cooldown > 0 ? cooldown : FALLBACK_SKILL_COOLDOWN_MS;
	}

	private static boolean targetTooFar(Npc owner, NpcSkillEntry entry) {
		Properties prop = entry.getSkillTemplate().getProperties();
		if (prop.getFirstTarget() != FirstTargetAttribute.ME && entry.getTemplate().getTarget() != NpcSkillTargetAttribute.NONE
			&& entry.getTemplate().getTarget() != NpcSkillTargetAttribute.MOST_HATED && entry.getTemplate().getTarget() != NpcSkillTargetAttribute.ME
			&& entry.getTemplate().getTarget() != NpcSkillTargetAttribute.FRIEND) {
			if (owner.getChaseTarget() instanceof Creature target) {
				if (target.isDead() || !owner.canSee(target)) {
					return true;
				}
				if (prop.getTargetType() != TargetRangeAttribute.AREA && prop.getFirstTargetRange() != 0) {
					if (!PositionUtil.isInRange(owner, target, prop.getFirstTargetRange(), false)) {
						return true;
					}
				}
			} else {
				return true;
			}
		}
		return false;
	}

}
