package com.aionemu.gameserver.ai.manager;

import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.AiLogCategory;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;

/**
 * The AI tick of a fighting NPC, runs about every 2 s for each NPC. It runs only while the NPC is in
 * FIGHT: NpcAI starts it when the fight starts and when a flight ends, plans every next run itself, and cancels it on every leave of FIGHT.
 * The tick only triggers checks, in this order, and never interrupts a running movement step or an attack animation:
 * <ol>
 * <li>The chase time has run out: the target is given up when no movement step, attack animation or skill cast runs, else at the end of the running action (see {@link AttackManager#giveUpWhenIdle}). No further check runs in this tick.</li>
 * <li>The chase target is missing, dead, despawned, or in another world or instance: the combat decision runs, which switches to the most hated creature
 * or gives up.</li>
 * <li>The NPC is immobile and waits out of reach, with no attack animation running: the combat decision runs, so the target-in-reach test runs again.</li>
 * </ol>
 * Anything else is left to the normal decision flow.
 */
public final class FightTick {

	private FightTick() {
	}

	/**
	 * Runs one tick of a fighting NPC. Does nothing unless the NPC is still in FIGHT. The caller plans the next tick, see {@link NpcAI#startFightTick}.
	 */
	public static void run(NpcAI npcAI) {
		if (!npcAI.fightTickMayRun())
			return;
		Npc npc = npcAI.getOwner();
		boolean expired = ChaseTimeLimit.isExpired(npc);
		boolean targetValid = isChaseTargetValid(npc);
		boolean immobileAndWaiting = !npcAI.isMoveSupported() && isWaitingOutOfReach(npc);
		switch (nextAction(expired, targetValid, immobileAndWaiting)) {
			case GIVE_UP -> {
				if (npcAI.isLogging())
					AILogger.info(npcAI, AiLogCategory.TARGET, "FightTick: chase time ran out");
				AttackManager.giveUpWhenIdle(npcAI);
			}
			case REQUEST_DECISION -> npcAI.requestCombatAction();
			case NOTHING -> {
			}
		}
	}

	/**
	 * The decision of one tick. The first matching rule wins, so a give-up runs no further check.
	 *
	 * @param chaseTimeRanOut    the chase time of the template has run out
	 * @param targetValid        the chase target is a living creature of the NPC's world and instance
	 * @param immobileAndWaiting the NPC cannot move and waits out of reach with no attack animation running
	 * @return the action of this tick
	 */
	public static FightTickAction nextAction(boolean chaseTimeRanOut, boolean targetValid, boolean immobileAndWaiting) {
		if (chaseTimeRanOut)
			return FightTickAction.GIVE_UP;
		if (!targetValid || immobileAndWaiting)
			return FightTickAction.REQUEST_DECISION;
		return FightTickAction.NOTHING;
	}

	/**
	 * Whether the chase target is a living spawned creature of the NPC's world and instance. A missing target is not valid.
	 */
	private static boolean isChaseTargetValid(Npc npc) {
		return npc.getChaseTarget() instanceof Creature target && target.isSpawned() && !target.isDead()
				&& target.getWorldId() == npc.getWorldId() && target.getInstanceId() == npc.getInstanceId();
	}

	/**
	 * Whether no attack animation runs and the NPC cannot attack its chase target from where it stands.
	 */
	private static boolean isWaitingOutOfReach(Npc npc) {
		long now = System.currentTimeMillis();
		boolean animationRunning = npc.getGameStats().getAnimationEnd() > now || npc.getGameStats().getAutoAttackAnimationEnd() > now;
		return !animationRunning && !SimpleAttackManager.canAttackTargetFromHere(npc);
	}
}
