package com.aionemu.gameserver.taskmanager.tasks;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.utils.ThreadPoolManager;

/**
 * Handles a position change of a creature at once, like the original server, where every position change of a user, every client controlled move of an
 * NPC (summon) and every movement step of an NPC checks sight at once: the NPCs that know the creature are told that it
 * moved, and a moving NPC also checks every creature it knows. The check runs in the general thread pool, so the calling thread (network thread, movement
 * step) is not blocked. While a check of a creature is pending, further position changes do not add another one: the pending check reads the newest
 * position.
 * <p>
 * Difference to the original: the original server checks an NPC at the end point of the step it starts (its stored position jumps there), and a
 * player in fear or confusion at the end point of the fear step. We check at the creature's current position instead.
 */
public final class CreatureMoveNotifier {

	private static final Logger log = LoggerFactory.getLogger(CreatureMoveNotifier.class);

	/** Object ids of the creatures whose check is scheduled but has not started yet. */
	private static final Set<Integer> creaturesWithPendingCheck = ConcurrentHashMap.newKeySet();

	private CreatureMoveNotifier() {
	}

	public static void notifyMove(Creature creature) {
		if (creature instanceof Player player && player.isUsingFlightTransporterOrWindstream())
			return;
		if (creaturesWithPendingCheck.add(creature.getObjectId())) {
			ThreadPoolManager.getInstance().execute(() -> {
				creaturesWithPendingCheck.remove(creature.getObjectId());
				if (creature.isSpawned()) {
					notifyKnownNpcs(creature);
					if (creature instanceof Npc npc && npc.getAi() instanceof NpcAI npcAI)
						checkKnownCreatures(npc, npcAI);
				}
			});
		}
	}

	/**
	 * In Reshanta at most 200 creatures are told about a move (max_move_broadcast_count 200, min_move_broadcast_range 75 in the client's WorldId.xml).
	 */
	private static int broadcastLimit(Creature creature) {
		return creature.getWorldId() == 400010000 ? 200 : Integer.MAX_VALUE;
	}

	/** Tells every NPC in the creature's known list that the creature moved. */
	private static void notifyKnownNpcs(Creature creature) {
		if (creature.isDead())
			return;

		creature.getKnownList().stream()
			.filter(o -> o.get() instanceof Npc)
			.limit(broadcastLimit(creature))
			.forEach(o -> notifyCreatureMoved((Npc) o.get(), creature));
	}

	/**
	 * Checks every living creature the NPC knows once for aggro, sending CREATURE_MOVED to each. Used at every movement step of a moving NPC, and when the NPC's return home ends in idle (see ReturningEventHandler), so an enemy standing still in range is attacked. Each check logs its own errors and the loop goes on.
	 * Nothing is sent while the AI does not accept CREATURE_MOVED now (fighting, returning, fleeing, feared): the AI would discard the event.
	 */
	public static void checkKnownCreatures(Npc npc, NpcAI npcAI) {
		if (npc.isDead() || !npcAI.canAcceptEvent(AIEventType.CREATURE_MOVED))
			return;
		npc.getKnownList().stream()
			.filter(o -> o.get() instanceof Creature other && !other.isDead())
			.limit(broadcastLimit(npc))
			.forEach(o -> {
				try {
					npcAI.onCreatureEvent(AIEventType.CREATURE_MOVED, (Creature) o.get());
				} catch (Exception ex) {
					log.error("{} could not check {}", npc, o.get(), ex);
				}
			});
	}

	private static void notifyCreatureMoved(Npc npc, Creature creature) {
		try {
			if (npc.getAi().getState() == AIState.DIED || npc.isDead()) {
				if (npc.getAi().isLogging()) {
					AILogger.moveinfo(npc, "WARN: NPC died but still in knownlist");
				}
				return;
			}
			npc.getAi().onCreatureEvent(AIEventType.CREATURE_MOVED, creature);
		} catch (Exception ex) {
			log.error("Could not notify {} about movement of {}", npc, creature, ex);
		}
	}
}
