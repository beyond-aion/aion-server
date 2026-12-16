package com.aionemu.gameserver.ai.manager;

import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.stats.container.NpcGameStats;

/**
 * The chase time limit of a fighting NPC: the template gives a time in seconds (max_chase_time). The deadline is the latest renewal
 * (normal attack, damage, skill, hate, or the start of the fight) plus that time. The fight tick (see {@link FightTick}) checks the deadline every period.
 * The template value 0 (or a missing value) is never given up by time, because such an NPC has no deadline. The value -1 keeps the distance and
 * home rules instead, see {@link AttackManager#usesDistanceRules}.
 */
public final class ChaseTimeLimit {

	private ChaseTimeLimit() {
	}

	/**
	 * @return true if the chase time of a limited template has run out; always false without a limit or before any renewal of the fight
	 */
	public static boolean isExpired(Npc npc) {
		if (!npc.getObjectTemplate().isChaseTimeLimited())
			return false;
		long deadline = getDeadlineFor(npc);
		return deadline != 0 && System.currentTimeMillis() >= deadline;
	}

	/**
	 * @return the deadline in epoch milliseconds, or 0 if no time of this fight has been recorded yet
	 */
	private static long getDeadlineFor(Npc npc) {
		NpcGameStats stats = npc.getGameStats();
		long latestRenewal = Math.max(stats.getLastAttackTime(), stats.getLastAttackedTime());
		latestRenewal = Math.max(latestRenewal, stats.getLastHateTime());
		latestRenewal = Math.max(latestRenewal, stats.getLastSkillTime());
		latestRenewal = Math.max(latestRenewal, stats.getFightStartingTime());
		if (latestRenewal == 0)
			return 0;
		return latestRenewal + npc.getObjectTemplate().getMaxChaseTimeSeconds() * 1000L;
	}
}
