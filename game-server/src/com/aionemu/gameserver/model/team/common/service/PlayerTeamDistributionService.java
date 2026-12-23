package com.aionemu.gameserver.model.team.common.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import com.aionemu.gameserver.configs.main.CustomConfig;
import com.aionemu.gameserver.configs.main.DropConfig;
import com.aionemu.gameserver.configs.main.GroupConfig;
import com.aionemu.gameserver.controllers.attack.DamageInfo;
import com.aionemu.gameserver.controllers.attack.DamageList;
import com.aionemu.gameserver.controllers.attack.TeamDamageList;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.gameobjects.AionObject;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.player.Rates;
import com.aionemu.gameserver.model.team.TemporaryPlayerTeam;
import com.aionemu.gameserver.model.team.alliance.PlayerAlliance;
import com.aionemu.gameserver.model.team.league.League;
import com.aionemu.gameserver.model.templates.npc.FirstAttackSplitRate;
import com.aionemu.gameserver.model.templates.npc.NpcTemplate;
import com.aionemu.gameserver.services.abyss.AbyssPointsService;
import com.aionemu.gameserver.services.abyss.GloryPointsService;
import com.aionemu.gameserver.services.drop.DropRegistrationService;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.stats.StatFunctions;

/**
 * @author ATracer, nrg
 */
public class PlayerTeamDistributionService {

	/**
	 * This method will send a reward if a player is in a team
	 */
	public static void doReward(TemporaryPlayerTeam<?> team, int damage, Npc owner, TeamDamageList teamDamageList) {
		// Find team's members and determine highest level
		League league = team instanceof PlayerAlliance alliance ? alliance.getLeague() : null;
		PlayerTeamRewardStats filteredStats = new PlayerTeamRewardStats(owner, league == null ? team : league);
		filteredStats.creditKill();

		// the other alliances of a league share the quest progress and the loot, but each alliance only gets the rewards for its own damage
		List<Player> rewardedMembers = team.getMembers().stream().filter(filteredStats::canGetReward).toList();
		if (rewardedMembers.isEmpty() && !filteredStats.hasLivingPlayer)
			return;

		NpcTemplate template = owner.getObjectTemplate();
		FirstAttackSplitRate splitRate = template.getFirstAttackSplitRate();
		DamageInfo<AionObject> firstDamage = teamDamageList.getFirstDamage();
		boolean firstAttacker = firstDamage != null && firstDamage.getAttacker().equals(team);
		int totalDamage = teamDamageList.getTotalDamage();
		long teamXp = StatFunctions.calculateBaseExperienceReward(owner, damage, totalDamage, firstAttacker);
		// mentors gain nothing, but their share of the team's XP is lost
		long teamMentors = team.getMembers().stream().filter(Player::isMentor).count();
		teamXp = applyMentorPenalty(teamXp, teamMentors, team.size());
		// unlike XP, the other rewards don't count the damage of members who are dead or too far away, it is lost for the team
		int contributedDamage = teamDamageList.getContributedDamage();
		int countedDamage = teamDamageList.getDamageByTeam(team, filteredStats::canGetReward);
		// a team's AP and DP never round down to nothing
		int teamDp = StatFunctions.calculateTeamPool(template.getDp(), splitRate, countedDamage, contributedDamage, firstAttacker, true);
		boolean apAllowed = !(!filteredStats.mentors.isEmpty() && CustomConfig.MENTOR_GROUP_AP);
		int teamAp = !apAllowed ? 0
			: StatFunctions.calculateTeamPool(template.getAbyssPoint(), splitRate, countedDamage, contributedDamage, firstAttacker, true);
		int teamGp = StatFunctions.calculateTeamPool(template.getGloryPoint(), splitRate, countedDamage, contributedDamage, firstAttacker, false);
		float instanceApMultiplier = owner.getPosition().getWorldMapInstance().getInstanceHandler().getApMultiplier();
		Map<Player, Float> shares = DataManager.PARTY_EXP_MOD_TABLE.getShares(rewardedMembers);
		// mentors and dead players never get XP
		List<Player> xpMembers = rewardedMembers.stream().filter(p -> !p.isMentor() && !p.isDead()).toList();
		Map<Player, Float> xpShares = DataManager.PARTY_EXP_MOD_TABLE.getShares(xpMembers);
		for (Player member : rewardedMembers) {
			float levelMod = DataManager.PC_EXP_MOD_TABLE.getMultiplier(member.getLevel(), owner.getLevel());
			float xpShare = xpShares.getOrDefault(member, 0f);
			if (xpShare > 0) {
				long rewardXp = StatFunctions.calculateTeamMemberXp(teamXp, xpShare, levelMod);
				if (teamMentors > 0)
					rewardXp = Math.min(rewardXp, DataManager.MENTEE_EXP_LIMIT_TABLE.getExpLimit(member.getLevel()));
				member.getCommonData().addExp(rewardXp, Rates.XP_GROUP_HUNTING, template.getL10n());
			}
			float teamShare = shares.get(member);
			if (teamShare <= 0)
				continue;
			if (teamDp > 0)
				member.getCommonData().addDp(StatFunctions.calculateTeamMemberDp(teamDp, teamShare, levelMod, member.getLevel()));
			if (teamAp > 0)
				AbyssPointsService.addKillAp(member, owner, template.getAbyssRank(),
					StatFunctions.calculateTeamMemberAp(teamAp, teamShare, levelMod * instanceApMultiplier), Rates.AP_PVE);
			int rewardGp = Rates.GP.calcResult(member, StatFunctions.calculateTeamMemberGp(teamGp, teamShare, levelMod));
			if (rewardGp > 0)
				GloryPointsService.addGp(member.getObjectId(), rewardGp);
		}
	}

	/**
	 * Registers the drop for the group, alliance or league that won the loot.
	 */
	public static void registerDrop(AionObject team, Npc owner, DamageList damageList) {
		PlayerTeamRewardStats filteredStats = new PlayerTeamRewardStats(owner, team);
		if (!filteredStats.hasLivingPlayer || !filteredStats.mentors.isEmpty() && owner.getAi().getName().equals("chest"))
			return;
		Player looter = damageList.getMostDamagePlayer(filteredStats.players);
		if (looter == null) // the damage was dealt by mentors or by members who are too far away
			looter = filteredStats.players.stream().max(Comparator.comparingInt(Player::getLevel)).orElseThrow();
		DropRegistrationService.getInstance().registerDrop(owner, looter, filteredStats.highestLevel, filteredStats.players);
	}

	/**
	 * Mentors gain nothing, so their share of the team's XP is dropped before the rest is split among the members.
	 */
	static long applyMentorPenalty(long teamXp, long mentors, int teamSize) {
		return mentors > 0 ? teamXp - (long) ((float) mentors / teamSize * teamXp) : teamXp;
	}

	private static class PlayerTeamRewardStats {

		final List<Player> players = new ArrayList<>();
		final List<Player> mentors = new ArrayList<>();
		final boolean disableRangeChecks;
		final boolean rewardsDeadPlayers;
		int highestLevel = 0;
		boolean hasLivingPlayer = false;
		final Npc owner;

		PlayerTeamRewardStats(Npc owner, AionObject team) {
			this.owner = owner;
			this.disableRangeChecks = DropConfig.DISABLE_RANGE_CHECK_MAPS.contains(owner.getPosition().getMapId());
			this.rewardsDeadPlayers = owner.getPosition().getWorldMapInstance().getInstanceHandler().allowRewardsForDeadPlayers();
			if (team instanceof League league)
				league.getMembers().forEach(alliance -> alliance.forEach(this::add));
			else if (team instanceof TemporaryPlayerTeam<?> playerTeam)
				playerTeam.forEach(this::add);
		}

		private void add(Player member) {
			if (!isOnlineInRange(member))
				return;
			if (member.isMentor()) {
				mentors.add(member);
				return;
			}
			players.add(member);
			hasLivingPlayer |= !member.isDead();
			highestLevel = Math.max(highestLevel, member.getLevel());
		}

		void creditKill() {
			players.forEach(owner.getController()::creditKill);
			mentors.forEach(owner.getController()::creditKill);
		}

		boolean canGetReward(Player member) {
			return isOnlineInRange(member) && (!member.isDead() || rewardsDeadPlayers);
		}

		private boolean isOnlineInRange(Player member) {
			return member.isOnline() && PositionUtil.isInRange(member, owner, disableRangeChecks ? 9999 : GroupConfig.GROUP_MAX_DISTANCE);
		}
	}
}
