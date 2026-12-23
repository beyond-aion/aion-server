package com.aionemu.gameserver.controllers.attack;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

import com.aionemu.gameserver.model.Race;
import com.aionemu.gameserver.model.gameobjects.AionObject;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.team.TemporaryPlayerTeam;
import com.aionemu.gameserver.model.team.alliance.PlayerAlliance;
import com.aionemu.gameserver.model.team.league.League;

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

	/**
	 * @return The player who dealt the most damage among the given ones, null if none of them dealt damage.
	 */
	public Player getMostDamagePlayer(Collection<Player> players) {
		return getCreatureDamages().stream().filter(info -> info.getAttacker() instanceof Player player && players.contains(player))
			.max(Comparator.comparingInt(DamageInfo::getDamage)).map(info -> (Player) info.getAttacker()).orElse(null);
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

	/**
	 * The loot goes to whoever dealt the most damage among the race that dealt the most damage. The alliances of a league count as one team.<br>
	 * Nobody gets it if NPCs dealt more damage than each player race, or if NPCs of the winning race dealt at least as much as its best player or team.
	 *
	 * @param firstAttackSplitRate
	 *          share of the total damage that is credited to the first attacker, the rest is credited by damage
	 * @param canLootAlone
	 *          tells if the damage of a player without a team counts
	 * @return The player, group, alliance or league that gets the loot, null if nobody does.
	 */
	public AionObject findLootWinner(float firstAttackSplitRate, Predicate<Player> canLootAlone) {
		int totalDamage = getTotalDamage();
		DamageInfo<Creature> firstDamage = getCreatureDamages().stream().min(Comparator.comparingLong(DamageInfo::getFirstDamageTime)).orElse(null);
		Map<Race, Long> damageByRace = new HashMap<>();
		Map<Race, Long> npcDamageByRace = new HashMap<>();
		// Not retail: there, a team only beats the single players of its race if it also beats every single player of the other race
		Map<Race, Map<AionObject, Long>> playerDamageByRace = new HashMap<>();
		for (DamageInfo<Creature> info : getCreatureDamages()) {
			Creature attacker = info.getAttacker();
			AionObject looter = attacker instanceof Player player ? getLootingTeamOrPlayer(player) : null;
			boolean damageCounts = looter != attacker || canLootAlone.test((Player) attacker);
			long damage = damageCounts ? (long) ((1 - firstAttackSplitRate) * 100d * info.getDamage()) : 0;
			if (info == firstDamage)
				damage += (long) (firstAttackSplitRate * 100d * totalDamage);
			Race race = getLootRace(attacker);
			damageByRace.merge(race, damage, Long::sum);
			if (looter == null)
				npcDamageByRace.merge(race, damage, Long::sum);
			else
				playerDamageByRace.computeIfAbsent(race, _ -> new HashMap<>()).merge(looter, damage, Long::sum);
		}
		Race winnerRace = Race.NONE;
		long winnerRaceDamage = 0;
		for (Race race : new Race[] { Race.ELYOS, Race.ASMODIANS, Race.NONE }) {
			long damage = damageByRace.getOrDefault(race, 0L);
			if (damage > winnerRaceDamage) {
				winnerRace = race;
				winnerRaceDamage = damage;
			}
		}
		if (winnerRace == Race.NONE)
			return null;
		long npcDamage = npcDamageByRace.getOrDefault(winnerRace, 0L);
		return playerDamageByRace.getOrDefault(winnerRace, Map.of()).entrySet().stream().filter(entry -> entry.getValue() > npcDamage)
			.max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
	}

	private static AionObject getLootingTeamOrPlayer(Player player) {
		TemporaryPlayerTeam<?> team = player.getCurrentTeam();
		if (team == null)
			return player;
		League league = team instanceof PlayerAlliance alliance ? alliance.getLeague() : null;
		return league == null ? team : league;
	}

	/**
	 * @return The player race that the attacker fights for, {@link Race#NONE} if it doesn't belong to one of them.
	 */
	private static Race getLootRace(Creature attacker) {
		if (attacker instanceof Player player)
			return player.getRace();
		return switch (attacker.getBaseTribe()) {
			case PC, GUARD, GENERAL -> Race.ELYOS;
			case PC_DARK, GUARD_DARK, GENERAL_DARK -> Race.ASMODIANS;
			case null, default -> Race.NONE;
		};
	}
}
