package com.aionemu.gameserver.ai.handler;

import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.AiLogCategory;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.AISubState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.manager.AttackManager;
import com.aionemu.gameserver.ai.manager.EmoteManager;
import com.aionemu.gameserver.ai.manager.WalkManager;
import com.aionemu.gameserver.ai.state.NpcFleeState;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.skillengine.effect.AbnormalState;

/**
 * @author ATracer
 */
public class AttackEventHandler {

	public static void onAttack(NpcAI npcAI, Creature creature) {
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, AiLogCategory.TARGET, "onAttack");
		}
		if (creature == null || creature.isDead()) {
			return;
		}
		// during the wait after a flight an attacker in reach starts the fight (the flight is left first); otherwise the attack is ignored, see the flight
		if (npcAI.activeState() instanceof NpcFleeState flight) {
			flight.answerAttackDuringWait(npcAI, creature);
		}
		// TODO lock or better switch
		// a NPC on its way home keeps walking and ignores attacks, unless its target could not be attacked any more: then it fights again at once.
		// A restricted NPC waits for its teleport to the return goal and does not fight meanwhile; the damage stays booked.
		if (npcAI.isInState(AIState.RETURNING) && !npcAI.reactsLikeIdle())
			return;
		// an idle or walking NPC, or a walk home that accepts hate, does not fight a creature it cannot see: no attack state and no combat emote. Its damage
		// stays booked for the reward and its hate is dropped as with a hidden give-up. A standing or randomly walking NPC moved away from its spawn point walks home.
		if (npcAI.reactsLikeIdle() && !npcAI.getOwner().canSee(creature)) {
			npcAI.getOwner().getAggroList().stopHating(creature);
			npcAI.startWalkHomeWithoutFight();
			npcAI.getOwner().getLifeStats().triggerRestoreTask(); // no fight follows, so no loseAggro starts the regeneration; the booked damage stays
			return;
		}
		if (!npcAI.canThink()) {
			return;
		}
		npcAI.getOwner().getGameStats().renewLastAttackedTime();
		applyAttack(npcAI, creature, allowsFight(npcAI));
	}

	private static boolean allowsFight(NpcAI npcAI) {
		return npcAI.getState() != AIState.FEAR && npcAI.getState() != AIState.FLEE && !npcAI.getOwner().getEffectController().isAbnormalSetOrPending(AbnormalState.FEAR);
	}

	private static void applyAttack(NpcAI npcAI, Creature creature, boolean allowFight) {
		if (npcAI.isInState(AIState.WALKING)) {
			WalkManager.stopWalking(npcAI);
		}
		if (allowFight && npcAI.isInState(AIState.RETURNING))
			endReturnForFight(npcAI);
		if (allowFight && npcAI.setStateIfNot(AIState.FIGHT)) {
			npcAI.setReturningHome(false);
			if (npcAI.isLogging())
				AILogger.info(npcAI, AiLogCategory.TARGET, "onAttack() -> startAttacking");
			npcAI.setSubStateIfNot(AISubState.NONE);
			// Entering the attack state takes an attacker slot of the target.
			Npc owner = npcAI.getOwner();
			if (!npcAI.reserveAttackSlotFor(creature))
				return; // death/despawn may have won after the state transition
			if (npcAI.isLogging())
				AILogger.info(npcAI, AiLogCategory.ATTACK, "attack slot taken: dirIndex=" + owner.getAttackDirIndex() + " attackers=" + creature.getAttackSlots().count());
			if (npcAI.getOwner().canSee(creature))
				npcAI.getOwner().setTarget(creature);
			AttackManager.startAttacking(npcAI);
			ShoutEventHandler.onAttackBegin(npcAI);
		}
	}

	/**
	 * A NPC that walks home takes hate again and fights: the walk stops where it is, and the start delay of the walk and its deadline are cancelled, so
	 * neither moves or teleports the fighting NPC later.
	 */
	private static void endReturnForFight(NpcAI npcAI) {
		npcAI.getWorkQueue().cancelActionTimers(); // the start delay of the walk home
		npcAI.setReturningHome(false); // also cancels the return deadline
		npcAI.getOwner().getMoveController().abortMove();
	}

	public static void onForcedAttack(NpcAI npcAI) {
		onAttack(npcAI, (Creature) npcAI.getOwner().getTarget());
	}

	public static void onAttackComplete(NpcAI npcAI) {
		if (npcAI.isInState(AIState.FEAR))
			return;
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, AiLogCategory.ATTACK, "onAttackComplete: " + npcAI.getOwner().getGameStats().getLastAttackTimeDelta());
		}
		npcAI.getOwner().getGameStats().renewLastAttackTime();
		npcAI.requestCombatAction();
	}

	public static void onFinishAttack(NpcAI npcAI) {
		npcAI.forgetFleeTime(); // the fight is over: a flight time kept for a held strike is no longer valid
		if (!npcAI.canThink()) {
			return;
		}
		npcAI.cancelCombatActions();
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, AiLogCategory.ATTACK, "onFinishAttack");
		}
		Npc npc = npcAI.getOwner();
		EmoteManager.emoteStopAttacking(npc);
		ShoutEventHandler.onAttackEnd(npcAI);
		npc.getController().loseAggro(true);
		npc.setSkillNumber(0);
	}
}
