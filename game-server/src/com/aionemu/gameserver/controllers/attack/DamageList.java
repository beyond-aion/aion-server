package com.aionemu.gameserver.controllers.attack;

import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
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
		return findWinner(firstAttackSplitRate, canLootAlone).looter();
	}

	/**
	 * @return The player with the most damage among the race that dealt the most damage, even if a team of other players gets the loot. If no
	 *         player can get the loot, it's the NPC with the most damage of that race. Null if nobody dealt damage.
	 * @see #findLootWinner(float, Predicate)
	 */
	public Creature findKiller(float firstAttackSplitRate, Predicate<Player> canLootAlone) {
		return findWinner(firstAttackSplitRate, canLootAlone).killer();
	}

	private Winner findWinner(float firstAttackSplitRate, Predicate<Player> canLootAlone) {
		int totalDamage = getTotalDamage();
		DamageInfo<Creature> firstDamage = getCreatureDamages().stream().min(Comparator.comparingLong(DamageInfo::getFirstDamageTime)).orElse(null);
		Map<Race, RaceDamage> damageByRace = new EnumMap<>(Race.class);
		for (DamageInfo<Creature> info : getCreatureDamages()) {
			Creature attacker = info.getAttacker();
			AionObject looter = attacker instanceof Player player ? getLootingTeamOrPlayer(player) : null;
			boolean damageCounts = looter != attacker || canLootAlone.test((Player) attacker);
			long damage = damageCounts ? (long) ((1 - firstAttackSplitRate) * 100d * info.getDamage()) : 0;
			if (info == firstDamage)
				damage += (long) (firstAttackSplitRate * 100d * totalDamage);
			if (damage > 0)
				damageByRace.computeIfAbsent(getLootRace(attacker), _ -> new RaceDamage()).add(attacker, looter, damage);
		}
		Race winnerRace = Race.NONE;
		long winnerRaceDamage = 0;
		for (Race race : new Race[] { Race.ELYOS, Race.ASMODIANS, Race.NONE }) {
			RaceDamage damage = damageByRace.get(race);
			if (damage != null && damage.total > winnerRaceDamage) {
				winnerRace = race;
				winnerRaceDamage = damage.total;
			}
		}
		RaceDamage winner = damageByRace.get(winnerRace);
		if (winner == null)
			return new Winner(null, null);
		// Not retail: there, a team only beats the single players of its race if it also beats every single player of the other race
		AionObject looter = getMost(winner.byLooter);
		if (looter == null || winner.byLooter.get(looter) <= winner.npcTotal)
			return new Winner(null, getMost(winner.byNpc));
		return new Winner(looter, getMost(winner.byPlayer));
	}

	private static <T> T getMost(Map<T, Long> damages) {
		return damages.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
	}

	private record Winner(AionObject looter, Creature killer) {}

	private static class RaceDamage {

		private final Map<AionObject, Long> byLooter = new HashMap<>();
		private final Map<Creature, Long> byPlayer = new HashMap<>();
		private final Map<Creature, Long> byNpc = new HashMap<>();
		private long total, npcTotal;

		private void add(Creature attacker, AionObject looter, long damage) {
			total += damage;
			if (looter == null) {
				npcTotal += damage;
				byNpc.merge(attacker, damage, Long::sum);
			} else {
				byLooter.merge(looter, damage, Long::sum);
				byPlayer.merge(attacker, damage, Long::sum);
			}
		}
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
