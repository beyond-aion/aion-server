package com.aionemu.gameserver.ai.state;

import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.AiLogCategory;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.handler.ThinkEventHandler;
import com.aionemu.gameserver.ai.manager.AttackManager;
import com.aionemu.gameserver.ai.manager.SimpleAttackManager;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;

/**
 * The NPC fights its enemy.
 */
public final class NpcAttackState extends NpcState {

	@Override
	public AIState aiState() {
		return AIState.FIGHT;
	}

	/** Reached the enemy: stop moving and plan the next attack. */
	@Override
	public void onTargetReached(NpcAI ai) {
		ai.getOwner().getMoveController().abortMove();
		ai.requestCombatAction();
	}

	/** The enemy is too far: the attack manager moves the NPC closer or changes the attack. */
	@Override
	public void onTargetTooFar(NpcAI ai) {
		AttackManager.targetTooFar(ai);
	}

	/** Whether the NPC can attack its target from where it stands. */
	@Override
	public boolean isDestinationReached(NpcAI ai) {
		return ai.getOwner().getMoveController().navigationApplies() ? SimpleAttackManager.canAttackTargetFromHere(ai.getOwner())
				: SimpleAttackManager.isTargetInAttackRange(ai.getOwner());
	}

	/** Fighting: decides the next attack. */
	@Override
	public void think(NpcAI ai) {
		ThinkEventHandler.thinkAttack(ai);
	}

	/**
	 * Leaving the attack state frees the attacker slot the NPC holds at its enemy 
	 * and ends the fight, so the NPC has no enemy to walk to any more.
	 */
	@Override
	public void onExit(NpcAI ai) {
		Npc npc = ai.getOwner();
		Creature target = ai.releaseAttackSlot();
		if (target != null && ai.isLogging())
			AILogger.info(ai, AiLogCategory.ATTACK, "attack slot released, attackers left: " + target.getAttackSlots().count());
		npc.setCombatTarget(null);
	}
}
