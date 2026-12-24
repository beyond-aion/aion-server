package com.aionemu.gameserver.model.skill;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.aionemu.gameserver.configs.main.CraftConfig;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.gameobjects.Persistable.PersistentState;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.services.SkillLearnService;
import com.aionemu.gameserver.utils.PacketSendUtility;

/**
 * @author IceReaper, orfeo087, Avol, AEJTester, Neon
 */
public final class PlayerSkillList implements SkillList<Player> {

	private final Map<Integer, PlayerSkillEntry> skills = new ConcurrentHashMap<>();
	private final List<PlayerSkillEntry> deletedSkills = new ArrayList<>();

	public PlayerSkillList() {

	}

	public PlayerSkillList(List<PlayerSkillEntry> playerSkills) {
		for (PlayerSkillEntry entry : playerSkills)
			skills.put(entry.getSkillId(), entry);
	}

	public List<PlayerSkillEntry> getAllSkills() {
		return new ArrayList<>(skills.values());
	}

	public List<PlayerSkillEntry> getDeletedSkills() {
		synchronized (deletedSkills) {
			return new ArrayList<>(deletedSkills);
		}
	}

	public PlayerSkillEntry getSkillEntry(int skillId) {
		return skills.get(skillId);
	}

	@Override
	public boolean addSkill(Player player, int skillId, int skillLevel) {
		return addSkill(player, skillId, skillLevel, false);
	}

	public boolean addTemporarySkill(Player player, int skillId, int skillLevel) {
		return addSkill(player, skillId, skillLevel, true);
	}

	private synchronized boolean addSkill(Player player, int skillId, int skillLevel, boolean isTemporary) {
		PlayerSkillEntry existingSkill = skills.get(skillId);
		boolean isNew = true;
		if (existingSkill != null) {
			if (skillLevel <= existingSkill.getSkillLevel())
				return false;
			existingSkill.setSkillLvl(skillLevel);
			isNew = false;
		} else {
			skills.put(skillId, new PlayerSkillEntry(player, skillId, skillLevel, isTemporary ? PersistentState.NOACTION : PersistentState.NEW));
		}
		SkillLearnService.onLearnSkill(player, skillId, skillLevel, isNew);
		return true;
	}

	/**
	 * Only for usage with gathering and crafting skills. A skill at its current maximum keeps the experience for the level, but needs a promotion.
	 */
	public synchronized void addSkillXp(Player player, int skillId, int skillXp) {
		PlayerSkillEntry skill = getSkillEntry(skillId);
		int skillLvl = skill.getSkillLevel();
		int requiredXp = skill.isTappingSkill() ? DataManager.PROFESSION_EXPERIENCE_TABLE.getGatheringExp(skillLvl)
			: DataManager.PROFESSION_EXPERIENCE_TABLE.getCraftingExp(skillLvl);
		if (skill.getCurrentXp() + skillXp <= requiredXp) {
			skill.setCurrentXp(skill.getCurrentXp() + skillXp);
		} else if (needsPromotion(skill)) {
			skill.setCurrentXp(requiredXp);
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_CRAFT_INFO_MAXPOINT_UP());
		} else {
			skill.setSkillLvl(skillLvl + 1);
			SkillLearnService.onLearnSkill(player, skillId, skillLvl + 1, false);
		}
	}

	private static boolean needsPromotion(PlayerSkillEntry skill) {
		return switch (skill.getSkillLevel()) {
			case 49 -> skill.getSkillId() == 30001; // only Daevas can improve further, with other skills
			case 99, 199, 299, 399 -> true;
			case 449 -> !skill.isTappingSkill();
			case 499, 549 -> !skill.isTappingSkill() || !CraftConfig.DISABLE_AETHER_AND_ESSENCE_TAPPING_CAP;
			default -> false;
		};
	}

	@Override
	public boolean isSkillPresent(int skillId) {
		return skills.containsKey(skillId);
	}

	@Override
	public int getSkillLevel(int skillId) {
		return skills.get(skillId).getSkillLevel();
	}

	@Override
	public synchronized boolean removeSkill(int skillId) {
		PlayerSkillEntry entry = skills.remove(skillId);
		if (entry == null)
			return false;
		entry.setPersistentState(PersistentState.DELETED);
		synchronized (deletedSkills) {
			deletedSkills.add(entry);
		}
		return true;
	}

	@Override
	public int size() {
		return skills.size();
	}
}
