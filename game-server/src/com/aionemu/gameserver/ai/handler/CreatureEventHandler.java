package com.aionemu.gameserver.ai.handler;

import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.ai.manager.AttackManager;
import com.aionemu.gameserver.configs.main.AIConfig;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.state.CreatureVisualState;
import com.aionemu.gameserver.model.templates.npc.NpcTemplateType;
import com.aionemu.gameserver.questEngine.QuestEngine;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.services.TribeRelationService;
import com.aionemu.gameserver.skillengine.effect.AbnormalState;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * @author ATracer
 */
public class CreatureEventHandler {

	private static final float HIGHER_LEVEL_SIGHT_FACTOR = 0.85f;

	/**
	 * @param npcAI
	 * @param creature
	 */
	public static void onCreatureMoved(NpcAI npcAI, Creature creature) {
		checkAggro(npcAI, creature);
		if (creature instanceof Player) {
			Player player = (Player) creature;
			QuestEngine.getInstance().onAtDistance(new QuestEnv(npcAI.getOwner(), player, 0));
		}
	}

	/**
	 * @param npcAI
	 * @param creature
	 */
	public static void onCreatureSee(NpcAI npcAI, Creature creature) {
		if (npcAI.clearTargetLostIfCurrent(creature)) { // see the exact lost target again after hide end
			npcAI.requestCombatAction();
			return;
		}
		checkAggro(npcAI, creature);
		if (creature instanceof Player) {
			Player player = (Player) creature;
			QuestEngine.getInstance().onAtDistance(new QuestEnv(npcAI.getOwner(), player, 0));
		}
	}

	protected static void checkAggro(NpcAI ai, Creature creature) {
		if (ai.isInState(AIState.FIGHT))
			return;

		if (ai.isInState(AIState.RETURNING))
			return;

		if (ai.isInState(AIState.FLEE)) // the flight and its pause after the give-up do not aggro, like the way home
			return;

		if (ai.isReturningHome() && !AIConfig.AGGRO_WHILE_RETURNING)
			return;

		if (creature.isDead())
			return;

		if (creature.isInVisualState(CreatureVisualState.BLINKING))
			return;

		if (creature.isFlag())
			return;

		Npc owner = ai.getOwner();
		if (!owner.isSpawned())
			return;

		if (!owner.canSee(creature))
			return;

		if (owner.getEffectController().isAbnormalSet(AbnormalState.SANCTUARY))
			return;

		if (!owner.getPosition().isMapRegionActive())
			return;

		if (isInSeeRange(creature, owner)) {
			ai.handleCreatureDetected(creature); // TODO: Move to AIEventType, prevent calling multiple times
			if (TribeRelationService.isAggressive(owner, creature) && !TribeRelationService.isFriend(owner, creature) && creature.isEnemyFrom(owner)) {
				// a creature beyond the chase distance would be given up at once, and the look-around at the end of that fight would aggro it again
				if (levelAllowsAggro(owner, creature) && AttackManager.isWithinChaseDistance(owner, creature) && GeoService.getInstance().canSee(owner, creature)) {
					ShoutEventHandler.onSee(ai, creature);
					if (ai.canThink())
						ai.onCreatureEvent(AIEventType.CREATURE_AGGRO, creature);
				}
			} else { // non aggressive (should we consider also using geo canSee checks here?)
				ShoutEventHandler.onSee(ai, creature);
			}
		}
	}

	private static boolean isInSeeRange(Creature creature, Npc npc) {
		if (npc.getAggroAngle() == 0 || npc.getAggroRange() == 0)
			return false;
		if (!PositionUtil.isInRange(npc, creature, npc.getAggroRange(), false))
			return false;
		return PositionUtil.isInFrontOf(creature, npc, npc.getAggroAngle() / 2f) || PositionUtil.isInRange(npc, creature, npc.getShortAggroRange(), false);
	}

	/**
	 * Whether the level difference lets the NPC notice the creature: not at all from 10 levels above, only within 85 % of its aggro range from 3 levels above. Guards and summoned pets have no level rule.
	 */
	private static boolean levelAllowsAggro(Npc owner, Creature creature) {
		NpcTemplateType type = owner.getObjectTemplate().getNpcTemplateType();
		if (type == NpcTemplateType.GUARD || type == NpcTemplateType.ABYSS_GUARD || type == NpcTemplateType.SUMMON_PET)
			return true;
		int levelsAbove = creature.getLevel() - owner.getLevel();
		if (levelsAbove >= 10)
			return false;
		if (levelsAbove >= 3)
			return PositionUtil.isInRange(owner, creature, owner.getAggroRange() * HIGHER_LEVEL_SIGHT_FACTOR, false);
		return true;
	}
}
