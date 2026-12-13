package com.aionemu.gameserver.ai.manager;

import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.AiLogCategory;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;

/**
 * @author ATracer
 */
public class FollowManager {

	public static void targetTooFar(NpcAI npcAI) {
		Npc npc = npcAI.getOwner();
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, AiLogCategory.TARGET, "Follow manager - targetTooFar");
		}
		if (npcAI.isMoveSupported()) {
			VisibleObject target = npc.getTarget();
			if (npc.isSpawned() && !npc.isDead() && npcAI.isInState(AIState.FOLLOWING)
				&& target != null && target.isSpawned() && !npcAI.isDestinationReached())
				npc.getMoveController().moveToTargetObject();
		}
	}
}
