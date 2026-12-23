package com.aionemu.gameserver.ai.handler;

import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.AISubState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.NpcTimer;
import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.ai.manager.WalkManager;
import com.aionemu.gameserver.controllers.attack.AggroTarget;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.templates.npc.NpcRotation;
import com.aionemu.gameserver.model.templates.spawns.SpawnTemplate;
import com.aionemu.gameserver.network.aion.serverpackets.SM_HEADING_UPDATE;
import com.aionemu.gameserver.utils.PacketSendUtility;

/**
 * @author ATracer
 */
public class ThinkEventHandler {

	public static void onThink(NpcAI npcAI) {
		if (npcAI.isDead()) {
			AILogger.info(npcAI, "can't think in dead state");
			return;
		}
		if (!npcAI.setThinking()) {
			AILogger.info(npcAI, "skipped onThink because AI is already thinking");
			return;
		}
		try {
			if (!npcAI.getOwner().getPosition().isMapRegionActive() || npcAI.getSubState() == AISubState.FREEZE) {
				thinkInInactiveRegion(npcAI);
				return;
			}
			if (npcAI.isLogging()) {
				AILogger.info(npcAI, "think in ai state: " + npcAI.getState());
			}
			npcAI.activeState().think(npcAI);
		} finally {
			npcAI.unsetThinking();
		}
	}

	private static void thinkInInactiveRegion(NpcAI npcAI) {
		if (npcAI.isInState(AIState.WALKING)) {
			WalkManager.stopWalking(npcAI);
			return;
		}
		if (!npcAI.canThink()) {
			return;
		}
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, "think (inactive region) in ai state: " + npcAI.getState());
		}
		switch (npcAI.getState()) {
			case FIGHT:
				thinkAttack(npcAI);
				break;
			default:
				if (!npcAI.getOwner().isAtSpawnLocation()) {
					npcAI.onGeneralEvent(AIEventType.NOT_AT_HOME);
				}
		}

	}

	public static void thinkAttack(NpcAI npcAI) {
		Npc npc = npcAI.getOwner();
		// the enemy the NPC fights, not the shown target: after a skill on itself the shown target is the NPC itself
		if (npc.getChaseTarget() instanceof Creature target && npc.getAggroList().isHating(target)) {
			npcAI.requestCombatAction();
			return;
		}
		Creature mostHated = npc.getAggroList().getTarget(AggroTarget.MOST_HATED);
		if (mostHated != null)
			npcAI.onCreatureEvent(AIEventType.TARGET_CHANGED, mostHated);
		else
			finishCombatThink(npcAI);
	}

	public static void finishCombatThink(NpcAI npcAI) {
		Npc npc = npcAI.getOwner();
		npcAI.setSubStateIfNot(AISubState.NONE);
		forgetFight(npc);
		npcAI.onGeneralEvent(AIEventType.ATTACK_FINISH);
		npcAI.onGeneralEvent(npc.isAtSpawnLocation() ? AIEventType.BACK_HOME : AIEventType.NOT_AT_HOME);
	}

	/** Forgets the plan of the last fight: queued skills, the last skill and the fight times. */
	public static void forgetFight(Npc npc) {
		npc.clearQueuedSkills();
		npc.getGameStats().setLastSkill(null);
		npc.getGameStats().resetFightStats();
	}

	public static void thinkIdle(NpcAI npcAI) {
		if (npcAI.isMoveSupported() && npcAI.getOwner().isWalker())
			WalkManager.startWalking(npcAI);
		else if (shouldResetHeading(npcAI))
			scheduleHeadingReset(npcAI);
	}

	public static void scheduleHeadingReset(NpcAI npcAI) {
		if (npcAI.getWorkQueue().isPending(NpcTimer.HEADING_RESET))
			return; // the earliest pending reset decides; a think that comes again within 500 ms must not push it back
		npcAI.getWorkQueue().schedule(NpcTimer.HEADING_RESET, System.currentTimeMillis() + 500, () -> {
			if (shouldResetHeading(npcAI)) {
				npcAI.getPosition().setH(npcAI.getOwner().getSpawn().getHeading());
				PacketSendUtility.broadcastPacket(npcAI.getOwner(), new SM_HEADING_UPDATE(npcAI.getOwner()));
			}
		});
	}

	public static boolean shouldResetHeading(NpcAI npcAI) {
		SpawnTemplate spawn = npcAI.getOwner().getSpawn();
		return npcAI.getTarget() == null && spawn != null && !npcAI.getOwner().hasStatic()
			&& npcAI.getOwner().getObjectTemplate().getRotation() != NpcRotation.NEVER
			&& !npcAI.getOwner().getMoveController().isInMove() && npcAI.getPosition().getHeading() != spawn.getHeading()
			&& npcAI.getOwner().isAtSpawnLocation();
	}
}
