package com.aionemu.gameserver.controllers;

import java.util.List;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.configs.main.MembershipConfig;
import com.aionemu.gameserver.configs.main.SecurityConfig;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.actions.PlayerMode;
import com.aionemu.gameserver.model.gameobjects.Gatherable;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.player.Rates;
import com.aionemu.gameserver.model.templates.gather.GatherableTemplate;
import com.aionemu.gameserver.model.templates.gather.Material;
import com.aionemu.gameserver.network.aion.serverpackets.SM_GATHER_UPDATE;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.services.PunishmentService;
import com.aionemu.gameserver.services.craft.ProfessionExpService;
import com.aionemu.gameserver.skillengine.task.GatheringTask;
import com.aionemu.gameserver.utils.ChatUtil;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.captcha.CAPTCHAUtil;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * @author ATracer, sphinx, Cura
 */
public class GatherableController extends VisibleObjectController<Gatherable> {

	private int gatherCount;
	private GatheringTask gatheringTask;

	public void startGathering(Player player) {
		if (!tryStartGathering(player))
			PacketSendUtility.sendPacket(player, new SM_GATHER_UPDATE());
	}

	private boolean tryStartGathering(Player player) {
		if (player.isDead())
			return false;
		boolean isBeginner = isBeginner(player);
		GatherableTemplate template = getOwner().getObjectTemplate();
		if (player.getLevel() < template.getLevelLimit()) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_MSG_CANT_GATHERING_B_LEVEL_CHECK(template.getLevelLimit()));
			return false;
		}
		if (player.isInPlayerMode(PlayerMode.RIDE) && !player.hasPermission(MembershipConfig.GATHERING_ALLOW_ON_MOUNT)) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_MSG_GATHER_RESTRICTION_RIDE());
			return false;
		}
		if (player.getInventory().isFull()) {
			PacketSendUtility.sendPacket(player,
				isBeginner ? SM_SYSTEM_MESSAGE.STR_GATHER_INVENTORY_IS_FULL() : SM_SYSTEM_MESSAGE.STR_EXTRACT_GATHER_INVENTORY_IS_FULL());
			return false;
		}
		if (player.getController().isUnderStance()) {
			PacketSendUtility.sendPacket(player, isBeginner ? SM_SYSTEM_MESSAGE.STR_SKILL_CAN_NOT_GATHER_WHILE_IN_CURRENT_STANCE()
				: SM_SYSTEM_MESSAGE.STR_SKILL_CAN_NOT_EXTRACT_GATHER_WHILE_IN_CURRENT_STANCE());
			return false;
		}
		if (!PositionUtil.isInRange(getOwner(), player, 3, false)) {
			PacketSendUtility.sendPacket(player, isBeginner ? SM_SYSTEM_MESSAGE.STR_GATHER_TOO_FAR_FROM_GATHER_SOURCE()
				: SM_SYSTEM_MESSAGE.STR_EXTRACT_GATHER_TOO_FAR_FROM_GATHER_SOURCE());
			return false;
		}
		if (!GeoService.getInstance().canSee(player, getOwner())) {
			PacketSendUtility.sendPacket(player,
				isBeginner ? SM_SYSTEM_MESSAGE.STR_GATHER_OBSTACLE_EXIST() : SM_SYSTEM_MESSAGE.STR_EXTRACT_GATHER_OBSTACLE_EXIST());
			return false;
		}
		if (player.isGatherRestricted()) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_MSG_CAPTCHA_REMAIN_RESTRICT_TIME(player.getGatherRestrictionDurationSeconds()));
			return false;
		}

		if (!checkPlayerSkill(player, template))
			return false;

		List<Material> materials = getMaterials(player, template);
		if (materials == null)
			return false;

		// CAPTCHA
		if (SecurityConfig.CAPTCHA_ENABLE) {
			if (SecurityConfig.CAPTCHA_APPEAR.equals(template.getSourceType()) || SecurityConfig.CAPTCHA_APPEAR.equals("ALL")) {
				int rate = SecurityConfig.CAPTCHA_APPEAR_RATE;
				if (template.getCaptchaRate() > 0)
					rate = (int) (template.getCaptchaRate() * 0.1f);

				if (Rnd.chance() < rate) {
					player.setCaptchaWord(CAPTCHAUtil.getRandomWord());
					player.setCaptchaImage(CAPTCHAUtil.createCAPTCHA(player.getCaptchaWord()).array());
					PunishmentService.setIsNotGatherable(player, 0, true, SecurityConfig.CAPTCHA_EXTRACTION_BAN_TIME * 1000L);
				}
			}
		}

		int chance = Rnd.nextInt(10000000);
		int current = 0;
		Material curMaterial = null;
		for (Material mat : materials) {
			current += mat.getRate();
			if (current >= chance) {
				curMaterial = mat;
				break;
			}
		}

		synchronized (this) {
			if (gatheringTask != null) {
				PacketSendUtility.sendPacket(player,
					isBeginner ? SM_SYSTEM_MESSAGE.STR_GATHER_OUCCPIED_BY_OTHER() : SM_SYSTEM_MESSAGE.STR_EXTRACT_GATHER_OCCUPIED_BY_OTHER());
				return false;
			}
			int skillLvlDiff = player.getSkillList().getSkillLevel(template.getHarvestSkill()) - template.getSkillLevel();
			gatheringTask = new GatheringTask(player, getOwner(), curMaterial, skillLvlDiff);
			gatheringTask.start();
		}
		return true;
	}

	/**
	 * Characters that have not ascended yet get their own set of gathering messages.
	 */
	private static boolean isBeginner(Player player) {
		return player.getLevel() < 10;
	}

	/**
	 * Checks whether player have needed skill for gathering and skill level is sufficient
	 */
	private boolean checkPlayerSkill(final Player player, final GatherableTemplate template) {
		int harvestSkillId = template.getHarvestSkill();
		if (!player.getSkillList().isSkillPresent(harvestSkillId)) {
			if (harvestSkillId == 30001) {
				PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_GATHER_INCORRECT_SKILL());
			} else {
				PacketSendUtility.sendPacket(player,
					SM_SYSTEM_MESSAGE.STR_GATHER_LEARN_SKILL(DataManager.SKILL_DATA.getSkillTemplate(harvestSkillId).getL10n()));
			}
			return false;
		}
		if (player.getSkillList().getSkillLevel(harvestSkillId) < template.getSkillLevel()) {
			PacketSendUtility.sendPacket(player,
				SM_SYSTEM_MESSAGE.STR_GATHER_OUT_OF_SKILL_POINT(DataManager.SKILL_DATA.getSkillTemplate(harvestSkillId).getL10n()));
			return false;
		}
		return true;
	}

	private List<Material> getMaterials(Player player, GatherableTemplate template) {
		if (template.getRequiredItemId() > 0) {
			if (template.getCheckType() == 1) {
				boolean hasRequiredItemEquipped = !player.getEquipment().getEquippedItemsByItemId(template.getRequiredItemId()).isEmpty();
				if (hasRequiredItemEquipped)
					return template.getExtraMaterials().getMaterial();
			} else if (template.getCheckType() == 2) {
				if (player.getInventory().getItemCountByItemId(template.getRequiredItemId()) < template.getEraseValue()) {
					String requiredItemL10n = ChatUtil.l10n(template.getRequiredItemNameId());
					PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_MSG_CANT_GATHERING_B_ITEM_CHECK(requiredItemL10n));
					return null;
				}
				return template.getExtraMaterials().getMaterial();
			}
		}
		return template.getMaterials().getMaterial();
	}

	public void completeInteraction() {
		boolean harvested;
		synchronized (this) {
			gatheringTask = null;
			harvested = ++gatherCount == getOwner().getObjectTemplate().getHarvestCount();
		}
		// deleted after the lock is released, so the deletion does not wait for other threads while holding this lock
		if (harvested) {
			if (getOwner().isInInstance())
				getOwner().getController().delete();
			else
				getOwner().getController().deleteAndScheduleRespawn();
		}
	}

	public void rewardSkillExp(Player player, int skillLvlDiff, boolean success) {
		GatherableTemplate template = getOwner().getObjectTemplate();
		int skillId = template.getHarvestSkill();
		if (!ProfessionExpService.isTooEasy(skillLvlDiff)) {
			int skillExp = success ? ProfessionExpService.rollSkillExp(skillLvlDiff, template.getAerialAdj()) : ProfessionExpService.MIN_SKILL_EXP;
			ProfessionExpService.addSkillExp(player, skillId, skillExp, 0, Rates.SKILL_XP_GATHERING);
		} else if (success) {
			PacketSendUtility.sendPacket(player,
				SM_SYSTEM_MESSAGE.STR_MSG_DONT_GET_PRODUCTION_EXP(DataManager.SKILL_DATA.getSkillTemplate(skillId).getL10n()));
		}
	}

	public void rewardExp(Player player, int skillLvlDiff) {
		if (ProfessionExpService.isTooEasy(skillLvlDiff))
			return;
		GatherableTemplate template = getOwner().getObjectTemplate();
		int sourceLvl = template.getSkillLevel();
		long exp = ProfessionExpService.calculateGatheringExp(sourceLvl, sourceLvl + skillLvlDiff, template.getHarvestSkill() == 30001);
		player.getCommonData().addExp(exp, Rates.XP_GATHERING);
		PacketSendUtility.sendPacket(player,
			isBeginner(player) ? SM_SYSTEM_MESSAGE.STR_GATHERING_SUCCESS_GETEXP() : SM_SYSTEM_MESSAGE.STR_EXTRACT_GATHERING_SUCCESS_GETEXP());
	}

	@Override
	public void onDespawn() {
		cancelGathering();
		super.onDespawn();
	}

	public void cancelGathering() {
		synchronized (this) {
			if (gatheringTask == null)
				return;
			gatheringTask.abort();
			gatheringTask = null;
		}
	}

	public int getGatheringPlayerId() {
		synchronized (this) {
			return gatheringTask == null ? 0 : gatheringTask.getGathererId();
		}
	}
}
