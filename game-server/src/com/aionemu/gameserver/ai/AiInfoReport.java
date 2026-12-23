package com.aionemu.gameserver.ai;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import com.aionemu.gameserver.ai.manager.DeferredGiveUp;
import com.aionemu.gameserver.ai.state.NpcUseSkillState;
import com.aionemu.gameserver.controllers.attack.AggroInfo;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.utils.PositionUtil;

/**
 * The state of an NPC in a few lines, for the admin command "ai info". It reads the values through the existing getters only and changes nothing. Values
 * without a getter are named as not readable.
 */
public final class AiInfoReport {

	private static final int HATE_TOP_COUNT = 3;

	private AiInfoReport() {
	}

	/** The report lines of the creature, joined by line breaks. */
	public static String describe(Creature owner) {
		AbstractAI<? extends Creature> ai = owner.getAi();
		List<String> lines = new ArrayList<>();
		lines.add("[AI info] " + owner.getName() + " (template " + owner.getObjectTemplate().getTemplateId() + ", object " + owner.getObjectId() + ")");
		lines.add("\tState: " + ai.getState() + ", substate: " + ai.getSubState());
		VisibleObject combatTarget = owner instanceof Npc npc ? npc.getCombatTarget() : null;
		VisibleObject chaseTarget = owner instanceof Npc npc ? npc.getChaseTarget() : null;
		lines.add("\tTarget shown: " + describeObject(owner.getTarget()) + ", combat: " + describeObject(combatTarget) + ", chase: "
			+ describeObject(chaseTarget));
		lines.add("\tHate top " + HATE_TOP_COUNT + ": " + describeHate(owner));
		lines.add("\tSpeed: current " + owner.getGameStats().getMovementSpeed().getCurrent() + ", normal " + owner.getGameStats().getMovementSpeed().getBase());
		lines.add("\tPosition: " + String.format(Locale.ROOT, "%.1f, %.1f, %.1f", owner.getX(), owner.getY(), owner.getZ()) + ", distance to chase target: "
			+ describeDistance(owner, chaseTarget));
		if (owner instanceof Npc npc) {
			describeNpc(npc, lines);
		}
		if (ai instanceof NpcAI npcAI) {
			describeNpcAi(npcAI, lines);
		}
		return String.join("\n", lines);
	}

	private static void describeNpc(Npc npc, List<String> lines) {
		lines.add("\tMovement: " + npc.getMoveController().describeMovementState());
		long stepEnd = npc.getWorkQueue().dueTime(NpcTimer.STEP_END);
		lines.add("\tStep: " + (stepEnd == 0 ? "none running" : "running until " + stepEnd + " (in " + (stepEnd - System.currentTimeMillis()) + " ms)")
			+ ", long or short step: not readable");
		Creature chase = npc.getChaseTarget() instanceof Creature creature ? creature : null;
		String attackers = chase == null ? "no chase target" : "attackers on the chase target: " + chase.getAttackSlots().count();
		lines.add("\tRing slot: direction index " + npc.getAttackDirIndex() + ", " + attackers);
		lines.add("\tHome distance: " + (npc.getSpawn() == null ? "no spawn" : String.format(Locale.ROOT, "%.1f m", npc.getDistanceToSpawnLocation())));
	}

	private static void describeNpcAi(NpcAI npcAI, List<String> lines) {
		lines.add("\tStack: " + npcAI.describeActiveState());
		lines.add("\tCombat schedule: " + npcAI.describeCombatSchedule());
		NpcUseSkillState skill = npcAI.currentSkillUseState();
		lines.add("\tSkill: " + (skill == null ? "none" : "id " + skill.skillId() + ", result due in " + (skill.deadline() - System.currentTimeMillis()) + " ms"));
		NpcReturnTrip trip = npcAI.currentReturnTrip();
		lines.add("\tReturn: " + (npcAI.isReturningHome() && trip != null ? "kind " + trip.kind() : "not walking home"));
		DeferredGiveUp giveUp = npcAI.pendingGiveUp();
		lines.add("\tPending give-up: " + (giveUp == null ? "none" : giveUp.reason() + " of " + describeObject(giveUp.target())));
		lines.add("\tFlight time left: not readable (no getter)");
	}

	private static String describeObject(VisibleObject object) {
		return object == null ? "none" : object.getName() + " #" + object.getObjectId();
	}

	private static String describeDistance(Creature owner, VisibleObject target) {
		return target == null ? "no chase target" : String.format(Locale.ROOT, "%.1f m", PositionUtil.getDistance(owner, target));
	}

	private static String describeHate(Creature owner) {
		String top = owner.getAggroList().stream()
			.sorted(Comparator.comparingInt(AggroInfo::getHate).reversed())
			.limit(HATE_TOP_COUNT)
			.map(info -> info.getAttacker().getName() + " hate " + info.getHate() + " damage " + info.getDamage())
			.collect(Collectors.joining("; "));
		return top.isEmpty() ? "none" : top;
	}
}
