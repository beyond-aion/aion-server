package com.aionemu.gameserver.ai.manager;

import java.util.Collections;
import java.util.List;

import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.AISubState;
import com.aionemu.gameserver.ai.NpcAI;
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

	public static void performAttack(NpcAI npcAI, int delay) {
		if (npcAI.getOwner().getObjectTemplate().getAttackRange() == 0) {
			if (npcAI.getOwner().getTarget() != null
				&& !PositionUtil.isInRange(npcAI.getOwner(), npcAI.getOwner().getTarget(), npcAI.getOwner().getAggroRange())) {
				npcAI.getOwner().getController().abortCast();
				npcAI.onGeneralEvent(AIEventType.TARGET_TOOFAR);
				return;
			}
		}
		if (npcAI.getOwner().getGameStats().tryChooseSkill()) {
			if (delay > 0) {
				AttackManager.scheduleAttackTimer(npcAI, delay);
			} else {
				npcAI.getOwner().getGameStats().cancelAttackTask();
				skillAction(npcAI);
			}
		}
	}

	/**
	 * Uses the chosen skill if it is due, or wakes the attack cycle again when it will be.
	 */
	static void skillActionWhenDue(NpcAI npcAI) {
		Npc owner = npcAI.getOwner();
		if (owner.isCasting()) // the end of the cast continues the attack cycle
			return;
		NpcSkillEntry skill = owner.getGameStats().getLastSkill();
		int delay = skill == null ? 0 : owner.getGameStats().getNextSkillInterval(skill);
		if (delay > 0)
			AttackManager.scheduleAttackTimer(npcAI, delay);
		else
			skillAction(npcAI);
	}

	protected static void skillAction(NpcAI npcAI) {
		if (npcAI.getSubState() != AISubState.CAST) {
			if (npcAI.getSubState() == AISubState.NONE && npcAI.getState() == AIState.FIGHT) // cast was interrupted, so resume attacking
				npcAI.think();
			return;
		}
		Npc owner = npcAI.getOwner();
		VisibleObject target = owner.getTarget();
		NpcSkillEntry skill = owner.getGameStats().getLastSkill();
		if (!(target instanceof Creature) || ((Creature) target).isDead() || skill == null) {
			npcAI.setSubStateIfNot(AISubState.NONE);
			npcAI.onGeneralEvent(AIEventType.TARGET_GIVEUP);
			return;
		}
		if (owner.getObjectTemplate().getAttackRange() == 0 && !PositionUtil.isInRange(owner, target, owner.getAggroRange())) {
			owner.getController().abortCast();
			npcAI.onGeneralEvent(AIEventType.TARGET_TOOFAR);
			return;
		}
		SkillTemplate template = skill.getSkillTemplate();
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, "Using skill " + skill.getSkillId() + " level: " + skill.getSkillLevel() + " duration: " + template.getDuration());
		}
		if (cantUseSkill(skill, owner)) {
			afterUseSkill(npcAI);
		} else {
			if (template.getProperties().getFirstTarget() == FirstTargetAttribute.ME) {
				owner.setTarget(owner);
			} else {
				NpcSkillTemplate temp = skill.getTemplate();
				int range = template.getProperties().getFirstTargetRange() == 0 ? Integer.MAX_VALUE : template.getProperties().getFirstTargetRange();
				VisibleObject newTarget = switch (temp.getTarget()) {
					case FRIEND -> owner.getKnownList().findObject(o -> o.isVisible() && o.get() instanceof Npc npc && !npc.isDeadOrDoomed() && !owner.isEnemy(npc)
							&& PositionUtil.isInRange(owner, npc, range, false) && GeoService.getInstance().canSee(owner, npc));
					case ME -> owner;
					case MOST_HATED -> owner.getAggroList().getTarget(AggroTarget.MOST_HATED);
					case SECOND_MOST_HATED -> owner.getAggroList().getTarget(AggroTarget.SECOND_MOST_HATED);
					case THIRD_MOST_HATED -> owner.getAggroList().getTarget(AggroTarget.THIRD_MOST_HATED);
					case RANDOM -> owner.getAggroList().getTarget(AggroTarget.RANDOM, range);
					case RANDOM_EXCEPT_CURRENT_TARGET -> owner.getAggroList().getTarget(AggroTarget.RANDOM_EXCEPT_CURRENT_TARGET, range);
					case NONE -> null;
				};
				if (newTarget != null)
					owner.setTarget(newTarget);
			}
			boolean success = owner.getController().useSkill(skill.getSkillId(), skill.getSkillLevel());
			if (!success) {
				afterUseSkill(npcAI);
			}
		}
	}

	public static boolean cantUseSkill(NpcSkillEntry skill, Creature owner) {
		return owner.isTransformed() && owner.getTransformModel().cantUseSkills()
			|| owner.getEffectController().isInAnyAbnormalState(AbnormalState.CANT_ATTACK_STATE)
			|| owner.getEffectController().isAbnormalSet(AbnormalState.SILENCE) && skill.getSkillTemplate().getType() == SkillType.MAGICAL
			|| owner.getEffectController().isAbnormalSet(AbnormalState.BIND) && skill.getSkillTemplate().getType() == SkillType.PHYSICAL;
	}

	public static void afterUseSkill(NpcAI npcAI) {
		npcAI.setSubStateIfNot(AISubState.NONE);
		npcAI.onGeneralEvent(AIEventType.ATTACK_COMPLETE);
	}

	public static NpcSkillEntry chooseNextSkill(NpcAI npcAI) {
		if (npcAI.isInSubState(AISubState.CAST)) {
			return null;
		}

		Npc owner = npcAI.getOwner();

		NpcSkillEntry queuedSkill = owner.getNextQueuedSkill();
		if (queuedSkill != null && queuedSkill.getNextSkillTime() == 0 && isReady(owner, queuedSkill)) {
			return getNpcSkillEntryIfNotTooFarAway(owner, queuedSkill);
		}

		if (((System.currentTimeMillis() - owner.getGameStats().getFightStartingTime()) > owner.getGameStats().getInitialSkillDelay())
			&& owner.getGameStats().canUseNextSkill()) {
			if (queuedSkill != null && isReady(owner, queuedSkill)) {
				return getNpcSkillEntryIfNotTooFarAway(owner, queuedSkill);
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
						return getNpcSkillEntryIfNotTooFarAway(owner, entry);
					}
				}
			}

			for (int priority : skillList.getPriorities()) {
				List<NpcSkillEntry> skillsByPriority = skillList.getSkillsSortedByPriority(priority);
				if (skillsByPriority.size() > 1)
					Collections.shuffle(skillsByPriority);
				for (NpcSkillEntry entry : skillsByPriority) {
					if (entry.getChainId() == 0 && isReady(owner, entry)) {
						return getNpcSkillEntryIfNotTooFarAway(owner, entry);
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

	// check for bind/silence/fear/stun etc debuffs on npc
	private static boolean isReady(Npc owner, NpcSkillEntry entry) {
		if (owner.isDeadOrDoomed())
			return false;
		if (cantUseSkill(entry, owner))
			return false;
		if (owner.getSkillCoolDown(entry.getSkillId()) > System.currentTimeMillis())
			return false;
		if (!entry.isReady(owner.getLifeStats().getHpPercentage(), System.currentTimeMillis() - owner.getGameStats().getFightStartingTime()))
			return false;
		return entry.conditionReady(owner);
	}

	private static boolean targetTooFar(Npc owner, NpcSkillEntry entry) {
		Properties prop = entry.getSkillTemplate().getProperties();
		if (prop.getFirstTarget() != FirstTargetAttribute.ME && entry.getTemplate().getTarget() != NpcSkillTargetAttribute.NONE
			&& entry.getTemplate().getTarget() != NpcSkillTargetAttribute.MOST_HATED && entry.getTemplate().getTarget() != NpcSkillTargetAttribute.ME) {
			if (owner.getTarget()instanceof Creature target) {
				if (target.isDead() || !owner.canSee(target)) {
					return true;
				}
				if (prop.getTargetType() != TargetRangeAttribute.AREA) {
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
