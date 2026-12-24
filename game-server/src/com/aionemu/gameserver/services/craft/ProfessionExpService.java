package com.aionemu.gameserver.services.craft;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.player.Rates;
import com.aionemu.gameserver.model.stats.container.StatEnum;

/**
 * Experience for gathering and crafting. The further the skill is above the source or recipe, the less there is to learn from it.
 *
 * @author Birthright
 */
public class ProfessionExpService {

	public static final int MIN_SKILL_EXP = 2;
	private static final int MAX_SKILL_LVL_DIFF = 40;

	/**
	 * @param skillLvlDiff
	 *          skill level minus the level of the source or recipe
	 * @return true if neither the skill nor the player gains experience anymore
	 */
	public static boolean isTooEasy(int skillLvlDiff) {
		return skillLvlDiff > MAX_SKILL_LVL_DIFF;
	}

	/**
	 * @param percent
	 *          share of the skill experience the source gives
	 */
	public static int rollSkillExp(int skillLvlDiff, int percent) {
		return Math.max(MIN_SKILL_EXP, percent * (Rnd.get(40, 50) - skillLvlDiff) / 100);
	}

	/**
	 * @param bonus
	 *          percentage that is added to the skill experience boosts of the player
	 */
	public static void addSkillExp(Player player, int skillId, int skillExp, int bonus, Rates rate) {
		StatEnum boostStat = StatEnum.getModifier(skillId);
		int percent = bonus + (boostStat == null ? 100 : player.getGameStats().getStat(boostStat, 100).getCurrent());
		player.getSkillList().addSkillXp(player, skillId, (int) (rate.calcResult(player, skillExp) * percent / 100));
	}

	public static long calculateGatheringExp(int sourceLvl, int skillLvl, boolean isHumanGathering) {
		if (isHumanGathering)
			return 9 * square(sourceLvl + 100) / 1000;
		return 9 * square(sourceLvl + 150) / 1000 * getExpMultiplier(skillLvl);
	}

	public static long calculateCraftingExp(int recipeLvl, int skillLvl) {
		return 12 * square(recipeLvl + 150) / 1000 * getExpMultiplier(skillLvl);
	}

	private static long square(long value) {
		return value * value;
	}

	private static int getExpMultiplier(int skillLvl) {
		return skillLvl >= 500 ? 3 : skillLvl >= 400 ? 2 : 1;
	}
}
