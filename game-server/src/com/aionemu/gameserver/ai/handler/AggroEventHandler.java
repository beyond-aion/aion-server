package com.aionemu.gameserver.ai.handler;

import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.templates.npc.NpcTemplateType;
import com.aionemu.gameserver.services.TribeRelationService;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * @author ATracer
 */
public class AggroEventHandler {

	private static final int SUPPORT_RANGE_OFFSET = 2; // might be <pushed_range> in client data

	public static void onAggro(NpcAI npcAI, Creature target) {
		Npc owner = npcAI.getOwner();
		// like the original, an NPC that sees an enemy adds hate at once, without delay
		ThreadPoolManager.getInstance().execute(new AggroNotifier(owner, target, true));
		owner.getWorldMapInstance().getInstanceHandler().onAggro(owner);
	}

	public static boolean onCreatureNeedsSupport(NpcAI npcAI, Creature creatureAskingForSupport) {
		Npc owner = npcAI.getOwner();
		if (!(enemyOf(creatureAskingForSupport) instanceof Creature attacker) || owner.getAggroList().isHating(attacker))
			return false;
		if (TribeRelationService.canHelpCreature(owner, creatureAskingForSupport) && isInSupportRange(owner, creatureAskingForSupport, attacker)) {
			scheduleSupport(npcAI, creatureAskingForSupport, attacker, false);
			return true;
		}
		return false;
	}

	public static boolean onCreatureNeedsSupportByGuard(NpcAI npcAI, Creature creatureAskingForSupport) {
		Npc owner = npcAI.getOwner();
		if (owner.getNpcTemplateType() != NpcTemplateType.GUARD && !owner.getTribe().isGuard())
			return false;
		if (!(enemyOf(creatureAskingForSupport) instanceof Player enemy) || owner.getAggroList().isHating(enemy))
			return false;
		if (owner.isEnemy(enemy) && isInSupportRange(owner, creatureAskingForSupport, enemy)) {
			scheduleSupport(npcAI, creatureAskingForSupport, enemy, true);
			return true;
		}
		return false;
	}

	private static boolean isInSupportRange(Npc npc, Creature creatureAskingForSupport, Creature target) {
		int range = npc.getAggroRange() + SUPPORT_RANGE_OFFSET;
		return PositionUtil.isInRange(npc, creatureAskingForSupport, range, false) && GeoService.getInstance().canSee(npc, creatureAskingForSupport)
			|| PositionUtil.isInRange(npc, target, range, false)  && GeoService.getInstance().canSee(npc, target);
	}

	/** The enemy the asking creature fights: an NPC's combat target (its shown target may be itself after a skill on itself), else the shown target. */
	private static VisibleObject enemyOf(Creature creature) {
		return creature instanceof Npc npc ? npc.getChaseTarget() : creature.getTarget();
	}

	private static void scheduleSupport(NpcAI helperAI, Creature asker, Creature target, boolean guardRequest) {
		Npc owner = helperAI.getOwner();
		long lifecycleGeneration = helperAI.getLifecycleGeneration();
		owner.getWorkQueue().runLater(() -> {
			if (isCurrentSupportRequest(helperAI, asker, target, guardRequest, lifecycleGeneration) && isInSupportRange(owner, asker, target))
				owner.getAggroList().addHate(target, 1);
		}, 500);
	}

	private static boolean isCurrentSupportRequest(NpcAI helperAI, Creature asker, Creature target, boolean guardRequest, long lifecycleGeneration) {
		Npc owner = helperAI.getOwner();
		if (owner.getAi() != helperAI || !helperAI.isActiveLifecycle(lifecycleGeneration)
			|| !owner.isSpawned() || owner.isDead() || !asker.isSpawned() || asker.isDead() || !target.isSpawned() || target.isDead()
			|| enemyOf(asker) != target || owner.getAggroList().isHating(target))
			return false;
		if (guardRequest)
			return (owner.getNpcTemplateType() == NpcTemplateType.GUARD || owner.getTribe().isGuard()) && target instanceof Player && owner.isEnemy(target);
		return TribeRelationService.canHelpCreature(owner, asker);
	}

}
