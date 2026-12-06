package com.aionemu.gameserver.ai.handler;

import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.AISubState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.NpcReturnTrip;
import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.ai.manager.AttackManager;
import com.aionemu.gameserver.ai.manager.EmoteManager;
import com.aionemu.gameserver.ai.manager.WalkManager;
import com.aionemu.gameserver.ai.state.NpcFleeState;
import com.aionemu.gameserver.configs.main.AIConfig;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.skillengine.effect.AbnormalState;

/**
 * @author ATracer
 */
public class AttackEventHandler {

	/**
	 * @param npcAI
	 * @param creature
	 */
	public static void onAttack(NpcAI npcAI, Creature creature) {
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, "onAttack");
		}
		if (creature == null || creature.isDead()) {
			return;
		}
		// during the wait after a flight an attacker in reach starts the fight (the flight is left first); otherwise the attack is ignored, see the flight
		if (npcAI.activeState() instanceof NpcFleeState flight) {
			flight.answerAttackDuringWait(npcAI, creature);
		}
		// TODO lock or better switch
		if (npcAI.isInState(AIState.RETURNING)) {
			if (!AIConfig.AGGRO_WHILE_RETURNING)
				return; // like the original, a NPC on its way home ignores the attack and keeps walking
			NpcReturnTrip trip = npcAI.currentReturnTrip();
			if (trip == null || !npcAI.getOwner().getMoveController().abortReturnMoveIfCurrent(trip))
				return; // an elapsed return fallback owns movement now
			npcAI.onGeneralEvent(AIEventType.NOT_AT_HOME);
			ReturningEventHandler.restartReturnMovement(npcAI);
			return;
		}
		if (!npcAI.canThink()) {
			return;
		}
		boolean allowFight = npcAI.getState() != AIState.FEAR && npcAI.getState() != AIState.FLEE && !npcAI.getOwner().getEffectController().isAbnormalSet(AbnormalState.FEAR)
			&& npcAI.getState() != AIState.CONFUSE && !npcAI.getOwner().getEffectController().isAbnormalSet(AbnormalState.CONFUSE);
		applyAttack(npcAI, creature, allowFight);
	}

	private static void applyAttack(NpcAI npcAI, Creature creature, boolean allowFight) {
		if (npcAI.isInState(AIState.WALKING)) {
			WalkManager.stopWalking(npcAI);
		}
		npcAI.getOwner().getGameStats().renewLastAttackedTime();
		if (allowFight && npcAI.setStateIfNot(AIState.FIGHT)) {
			npcAI.setReturningHome(false);
			if (npcAI.isLogging())
				AILogger.info(npcAI, "onAttack() -> startAttacking");
			npcAI.setSubStateIfNot(AISubState.NONE);
			// Entering the attack state takes an attacker slot of the target.
			Npc owner = npcAI.getOwner();
			if (!npcAI.reserveAttackSlotFor(creature))
				return; // death/despawn may have won after the state transition
			if (npcAI.isLogging())
				AILogger.info(npcAI, "attack slot taken: dirIndex=" + owner.getAttackDirIndex() + " attackers=" + creature.getAttackSlots().count());
			if (npcAI.getOwner().canSee(creature))
				npcAI.getOwner().setTarget(creature);
			AttackManager.startAttacking(npcAI);
			ShoutEventHandler.onAttackBegin(npcAI);
		}
	}

	/**
	 * @param npcAI
	 */
	public static void onForcedAttack(NpcAI npcAI) {
		onAttack(npcAI, (Creature) npcAI.getOwner().getTarget());
	}

	/**
	 * @param npcAI
	 */
	public static void onAttackComplete(NpcAI npcAI) {
		if (npcAI.isInState(AIState.FEAR) || npcAI.isInState(AIState.CONFUSE))
			return;
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, "onAttackComplete: " + npcAI.getOwner().getGameStats().getLastAttackTimeDelta());
		}
		npcAI.getOwner().getGameStats().renewLastAttackTime();
		npcAI.requestCombatAction();
	}

	/**
	 * @param npcAI
	 */
	public static void onFinishAttack(NpcAI npcAI) {
		npcAI.forgetFleeTime(); // the fight is over: a flight time kept for a held strike is no longer valid
		if (!npcAI.canThink()) {
			return;
		}
		npcAI.cancelCombatActions();
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, "onFinishAttack");
		}
		Npc npc = npcAI.getOwner();
		EmoteManager.emoteStopAttacking(npc);
		ShoutEventHandler.onAttackEnd(npcAI);
		npc.getController().loseAggro(true);
		npc.setSkillNumber(0);
	}
}
