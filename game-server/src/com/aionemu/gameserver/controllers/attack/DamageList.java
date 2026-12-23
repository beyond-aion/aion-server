package com.aionemu.gameserver.controllers.attack;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;

import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;

/**
 * List of combined creature damages, grouped by their master (if present, like with Summons and summoned objects).
 */
public class DamageList {

	private final Map<Creature, DamageInfo<Creature>> damageByCreature = new HashMap<>();

	DamageList(Collection<AggroInfo> aggroInfos, Creature owner, long now, long damageTimeoutMillis) {
		for (AggroInfo aggroInfo : aggroInfos) {
			if (aggroInfo.getDamage() <= 0 || aggroInfo.isDamageExpired(now, damageTimeoutMillis))
				continue;
			Creature attackerMaster = aggroInfo.getAttacker().getMaster();
			// Don't include damage from creatures outside the known list.
			if (!owner.getKnownList().knows(attackerMaster))
				continue;
			damageByCreature.computeIfAbsent(attackerMaster, DamageInfo::new).addDamage(aggroInfo.getDamage(), aggroInfo.getFirstDamageTime());
		}
	}

	public TeamDamageList toTeamDamages() {
		return new TeamDamageList(this);
	}

	public Collection<DamageInfo<Creature>> getCreatureDamages() {
		return damageByCreature.values();
	}

	public DamageInfo<Creature> getMostDamage() {
		return damageByCreature.values().stream().max(Comparator.comparingInt(DamageInfo::getDamage)).orElse(null);
	}

	public int getTotalDamage() {
		return getCreatureDamages().stream().mapToInt(DamageInfo::getDamage).sum();
	}

	/**
	 * AP, DP, GP and PvP XP are shared by this damage, but the XP for an NPC by {@link #getTotalDamage()}.
	 *
	 * @return The total damage without NPCs whose contribution is ignored, or the total damage if there is no other.
	 */
	public int getContributedDamage() {
		int damage = getCreatureDamages().stream().filter(info -> !isContributionIgnored(info.getAttacker())).mapToInt(DamageInfo::getDamage).sum();
		return damage == 0 ? getTotalDamage() : damage;
	}

	private static boolean isContributionIgnored(Creature attacker) {
		return attacker instanceof Npc npc && npc.getObjectTemplate().isIgnoreContribution();
	}

}
