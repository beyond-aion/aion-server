package com.aionemu.gameserver.ai.handler;

import java.util.List;

import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.AiLogCategory;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.AISubState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.NpcReturnTrip;
import com.aionemu.gameserver.ai.NpcTimer;
import com.aionemu.gameserver.ai.ReturnKind;
import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.ai.manager.AttackManager;
import com.aionemu.gameserver.ai.manager.EmoteManager;
import com.aionemu.gameserver.ai.manager.WalkManager;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.skill.NpcSkillEntry;
import com.aionemu.gameserver.model.templates.walker.RouteStep;
import com.aionemu.gameserver.network.aion.serverpackets.SM_HEADING_UPDATE;
import com.aionemu.gameserver.network.aion.serverpackets.SM_LOOKATOBJECT;
import com.aionemu.gameserver.skillengine.SkillEngine;
import com.aionemu.gameserver.skillengine.effect.AbnormalState;
import com.aionemu.gameserver.skillengine.model.DispelSlotType;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.taskmanager.tasks.CreatureMoveNotifier;
import com.aionemu.gameserver.utils.PacketSendUtility;

/**
 * @author ATracer
 */
public class ReturningEventHandler {

	/**
	 * Time in milliseconds the NPC stands after it gave up the fight before it starts walking home.
	 */
	private static final long RETURN_START_DELAY_MS = 1000;
	/**
	 * Maximum continuous time spent returning before the existing return-goal teleport fallback is applied. It applies to the run home only: a walk home
	 * after a target that cannot be attacked any more has no deadline.
	 */
	private static final long RETURN_TIMEOUT_MS = 60_000;
	/**
	 * Delay between a movement-restricting effect on a returning NPC and its teleport to the return goal. Meanwhile the NPC neither fights nor aggroes,
	 * see {@link NpcAI#reactsLikeIdle()}.
	 */
	private static final long RESTRICTION_TELEPORT_DELAY_MS = 500;
	/** Delay after the look-at packet of a turn to the spawn heading, when the spawn heading is sent once more. */
	private static final long HEADING_RESEND_DELAY_MS = 500;

	public static void onNotAtHome(NpcAI npcAI) {
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, AiLogCategory.FLEE_RETURN, "onNotAtHome");
		}
		if (!npcAI.isMoveSupported()) {
			npcAI.onGeneralEvent(AIEventType.BACK_HOME);
		} else if (npcAI.setStateIfNot(AIState.RETURNING)) {
			npcAI.setSubStateIfNot(AISubState.NONE);
			if (npcAI.isLogging())
				AILogger.info(npcAI, AiLogCategory.FLEE_RETURN, "returning and restoring");
			// The give-up that started this return is final here (see NpcAI.giveUp). A target that cannot be attacked any more ends in a walk home at walk
			// speed without a deadline; a chase time, distance or path give-up runs home under the return deadline.
			NpcReturnTrip trip = npcAI.beginReturnTrip(RETURN_TIMEOUT_MS);
			if (trip == null)
				return;
			startReturnEmote(npcAI, trip);
			if (trip.kind() == ReturnKind.RUN_HOME && trip.markTimeoutScheduled()) {
				npcAI.getWorkQueue().schedule(NpcTimer.RETURN_DEADLINE, trip.deadlineAt(), () -> onReturnTimeout(npcAI, trip));
			}
			startReturnMovement(npcAI, trip);
		}
	}

	/**
	 * The walk home of a trip with a deadline runs at run speed. A walk home without a deadline walks at walk speed, like an idle NPC: it has left the
	 * fight, so its shown target is cleared and the clients are told by the look-at packet of the target change.
	 */
	private static void startReturnEmote(NpcAI npcAI, NpcReturnTrip trip) {
		Npc npc = npcAI.getOwner();
		if (trip.kind() == ReturnKind.RUN_HOME) {
			EmoteManager.emoteStartReturning(npc);
			return;
		}
		if (npc.getTarget() != null)
			npc.setTarget(null);
		EmoteManager.emoteStartWalkingHome(npc, !npcAI.isReturnWithoutFight());
	}

	/** Reissues only the movement start for an existing return after an explicit restart; the original deadline remains in force. */
	public static void restartReturnMovement(NpcAI npcAI) {
		if (!npcAI.isInState(AIState.RETURNING) || !npcAI.isReturningHome())
			return;
		NpcReturnTrip trip = npcAI.currentReturnTrip();
		if (trip != null && !trip.isTimeoutClaimed()) {
			startReturnEmote(npcAI, trip);
			startReturnMovement(npcAI, trip);
		}
	}

	private static void startReturnMovement(NpcAI npcAI, NpcReturnTrip trip) {
		Npc npc = npcAI.getOwner();
		if (!npcAI.isCurrentReturnTrip(trip) || trip.isTimeoutClaimed())
			return;
		if (trip.isDeadlinePassed(System.currentTimeMillis())) {
			onReturnTimeout(npcAI, trip);
			return;
		}
		RouteStep routeStep = WalkManager.findReturnRouteStep(npc); // a path walker goes back to its route point, not to the spawn
		npc.getMoveController().cancelDeferredStop(); // the NPC stands without a stop packet until its way home starts
		npcAI.getWorkQueue().schedule(NpcTimer.MOVE_ACTION, System.currentTimeMillis() + RETURN_START_DELAY_MS, () -> {
			if (npcAI.isCurrentReturnTrip(trip) && !trip.isTimeoutClaimed()) {
				if (routeStep != null) {
					npc.getMoveController().returnToRouteStep(routeStep);
				} else {
					npc.getMoveController().clearReturningToRoute();
					npc.getMoveController().returnToSpawn();
				}
			}
		});
	}

	private static void onReturnTimeout(NpcAI npcAI, NpcReturnTrip trip) {
		if (!npcAI.isCurrentReturnTrip(trip) || trip.isTimeoutClaimed())
			return;
		Npc npc = npcAI.getOwner();
		RouteStep routeStep = npc.getMoveController().isReturningToRoute() ? null : WalkManager.findReturnRouteStep(npc);
		if (npcAI.isLogging())
			AILogger.info(npcAI, AiLogCategory.FLEE_RETURN, "return deadline elapsed, teleporting to return goal");
		npc.getMoveController().teleportToReturnGoalIfCurrent(routeStep, trip, true);
	}

	public static void onBackHome(NpcAI npcAI) {
		if (npcAI.hasReturnTripCompletionContext()) {
			NpcReturnTrip completedTrip = npcAI.consumeReturnTripCompletionContext();
			if (completedTrip != null && npcAI.isInState(AIState.IDLE) && npcAI.getOwner().isSpawned() && !npcAI.isDead())
				finishBackHome(npcAI, true, true);
			return;
		}
		boolean walkedHome = npcAI.isReturningHome(); // true when a return walk brought the NPC home, false when the fight ended at the spawn point
		npcAI.setReturningHome(false);
		finishBackHome(npcAI, walkedHome, npcAI.setStateIfNot(AIState.IDLE));
	}

	private static void finishBackHome(NpcAI npcAI, boolean walkedHome, boolean stateChanged) {
		if (npcAI.isLogging())
			AILogger.info(npcAI, AiLogCategory.FLEE_RETURN, "onBackHome");
		npcAI.getOwner().getMoveController().resetMovementMask();
		if (stateChanged) {
			npcAI.setSubStateIfNot(AISubState.NONE);
			if (walkedHome || shouldTurnToSpawnHeading(npcAI))
				turnToSpawnHeading(npcAI);
			npcAI.getOwner().getEffectController().removeByDispelSlotType(DispelSlotType.BUFF);
			EmoteManager.emoteStartIdling(npcAI.getOwner());
			if (walkedHome)
				npcAI.getOwner().getAggroList().clear(); // damage taken on the way home was for the reward only and must not count for a later fight
			npcAI.think();
			Npc npc = npcAI.getOwner();
			List<NpcSkillEntry> skills = npc.getSkillList().getPostSpawnSkills();
			if (!skills.isEmpty())
				skills.forEach(s -> SkillEngine.getInstance().getSkill(npc, s.getSkillId(), s.getSkillLevel(), npc).useWithoutPropSkill());
		}
		npcAI.getOwner().getGameStats().updateSpeedIfChanged(); // the final state (idle or walk mode) decides the speed sent, one packet only if it changed
		npcAI.getOwner().getPosition().getWorldMapInstance().getInstanceHandler().onBackHome(npcAI.getOwner());
		if (stateChanged && npcAI.getOwner().isSpawned() && !npcAI.isDead() && !npcAI.isInState(AIState.FIGHT))
			CreatureMoveNotifier.checkKnownCreatures(npcAI.getOwner(), npcAI);
	}

	/**
	 * A NPC that ends its fight at its spawn point without a return walk turns to the spawn heading too, unless it walks around on its own. Only a
	 * heading that differs is reset, so no packet goes out when the NPC already looks the right way.
	 *
	 * @param npcAI
	 * @return true when the NPC should turn to its spawn heading
	 */
	private static boolean shouldTurnToSpawnHeading(NpcAI npcAI) {
		Npc npc = npcAI.getOwner();
		if (npc.getSpawn() == null || !npc.isAtSpawnLocation() || (npcAI.isMoveSupported() && npc.isWalker()))
			return false;
		return npc.getPosition().getHeading() != npc.getSpawn().getHeading();
	}

	/**
	 * Turns the NPC to its spawn heading and broadcasts the look-at packet. Used only for a NPC at its spawn point, never for a route point. Does nothing
	 * without a spawn template. Called after the stop packet of the arrival and before the idle walk starts. The spawn heading is sent once more after
	 * {@link #HEADING_RESEND_DELAY_MS}, see {@link #resendSpawnHeading(NpcAI)}.
	 *
	 * @param npcAI
	 */
	private static void turnToSpawnHeading(NpcAI npcAI) {
		Npc npc = npcAI.getOwner();
		if (npc.getSpawn() == null)
			return;
		npc.getPosition().setH(npc.getSpawn().getHeading());
		PacketSendUtility.broadcastPacket(npc, new SM_LOOKATOBJECT(npc));
		npcAI.getWorkQueue().schedule(NpcTimer.HEADING_RESEND, System.currentTimeMillis() + HEADING_RESEND_DELAY_MS, () -> resendSpawnHeading(npcAI));
	}

	/**
	 * Broadcasts the spawn heading once more, if the NPC still stands idle and not moving at its spawn heading. A client that applied the heading of the last
	 * walk packet after the look-at packet then shows the spawn heading. Nothing is sent when the NPC is gone, dead, busy or turned elsewhere meanwhile.
	 *
	 * @param npcAI
	 */
	private static void resendSpawnHeading(NpcAI npcAI) {
		Npc npc = npcAI.getOwner();
		if (!npc.isSpawned() || npcAI.isDead() || !(npcAI.isInState(AIState.IDLE) || npcAI.isInState(AIState.WALKING)) || !npc.isAtSpawnLocation()
			|| npc.getMoveController().isInMove() || npc.getSpawn() == null)
			return;
		if (npc.getPosition().getHeading() != npc.getSpawn().getHeading())
			return;
		PacketSendUtility.broadcastPacket(npc, new SM_HEADING_UPDATE(npc));
	}

	/**
	 * A movement-restricting effect (see {@link AbnormalState#CANT_MOVE_STATE}) hit a NPC on its way home and restricts its return (see
	 * {@link NpcAI#restrictsReturn}). The effect is remembered, and the NPC is put on its return goal after {@link #RESTRICTION_TELEPORT_DELAY_MS}. The
	 * teleport happens even if the effect has ended meanwhile. A second restricting effect during the wait does not restart or double it. Other effects, and
	 * restricting effects that do not restrict the return, change nothing.
	 *
	 * @param npcAI
	 * @param effect
	 * @param countedTrip the return trip that counts for the effect, see NpcAI.countedReturnTrip; null if none counts
	 */
	public static void onEffectApplied(NpcAI npcAI, Effect effect, NpcReturnTrip countedTrip) {
		if (countedTrip == null || !npcAI.restrictsReturn(effect, countedTrip))
			return;
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, AiLogCategory.FLEE_RETURN, "restricting effect while returning, teleport to return goal after a delay");
		}
		npcAI.rememberReturnRestrictingEffect(effect);
		if (npcAI.getWorkQueue().isPending(NpcTimer.RETURN_RESTRICTION_TELEPORT))
			return;
		npcAI.getWorkQueue().schedule(NpcTimer.RETURN_RESTRICTION_TELEPORT, System.currentTimeMillis() + RESTRICTION_TELEPORT_DELAY_MS,
			() -> onRestrictionTeleportDue(npcAI, countedTrip));
	}

	/**
	 * The delayed teleport of a restricted walk home. It runs only for the same return trip, and only while the NPC is alive and spawned; the
	 * teleport itself checks the trip again.
	 */
	private static void onRestrictionTeleportDue(NpcAI npcAI, NpcReturnTrip trip) {
		Npc npc = npcAI.getOwner();
		if (!npc.isSpawned() || npc.isDead() || (trip != null && !npcAI.isCurrentReturnTrip(trip)))
			return;
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, AiLogCategory.FLEE_RETURN, "restriction delay elapsed, teleporting to return goal");
		}
		RouteStep routeStep = npc.getMoveController().isReturningToRoute() ? null : WalkManager.findReturnRouteStep(npc);
		npc.getMoveController().teleportToReturnGoalIfCurrent(routeStep, trip, false);
	}

	/**
	 * A movement-restricting effect ends. If it hit the NPC on its way home and the NPC is at home now, the NPC aggroes the effector again and fights
	 * it, or gives up later like any other chase. If the NPC is still on its way home, nothing happens.
	 *
	 * @param npcAI
	 * @param effect
	 */
	public static void onEffectEnd(NpcAI npcAI, Effect effect) {
		if (!npcAI.forgetReturnRestrictingEffect(effect))
			return;
		Npc npc = npcAI.getOwner();
		Creature effector = effect.getEffector();
		if (npcAI.isReturningHome() || !npc.isSpawned() || npc.isDead() || !npc.isAtSpawnLocation() || effector == null || effector.isDead()
			|| !npc.canSee(effector) || !AttackManager.isWithinChaseDistance(npc, effector))
			return;
		npc.getAggroList().addHate(effector, 1); // the ATTACK event of the new hate starts the fight
	}
}
