package com.aionemu.gameserver.services.craft;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.configs.main.LoggingConfig;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.actions.PlayerMode;
import com.aionemu.gameserver.model.gameobjects.Item;
import com.aionemu.gameserver.model.gameobjects.StaticObject;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.player.Rates;
import com.aionemu.gameserver.model.stats.container.StatEnum;
import com.aionemu.gameserver.model.templates.item.ItemQuality;
import com.aionemu.gameserver.model.templates.item.ItemTemplate;
import com.aionemu.gameserver.model.templates.recipe.ComboProduct;
import com.aionemu.gameserver.model.templates.recipe.Component;
import com.aionemu.gameserver.model.templates.recipe.ComponentsData;
import com.aionemu.gameserver.model.templates.recipe.RecipeTemplate;
import com.aionemu.gameserver.network.aion.serverpackets.SM_CRAFT_ANIMATION;
import com.aionemu.gameserver.network.aion.serverpackets.SM_CRAFT_UPDATE;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.questEngine.QuestEngine;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.restrictions.PlayerRestrictions;
import com.aionemu.gameserver.services.item.ItemPacketService.ItemAddType;
import com.aionemu.gameserver.services.item.ItemPacketService.ItemUpdateType;
import com.aionemu.gameserver.services.item.ItemService;
import com.aionemu.gameserver.services.item.ItemService.ItemUpdatePredicate;
import com.aionemu.gameserver.skillengine.task.CraftingTask;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.audit.AuditLogger;

/**
 * @author MrPoke, sphinx, synchro2, Evil_dnk, SVDNESS
 */
public class CraftService {

	private static final Logger log = LoggerFactory.getLogger("CRAFT_LOG");
	private static final int COMPONENT_RECOVERY_CHANCE = 2;

	public static void finishCrafting(Player player, RecipeTemplate recipetemplate, int critCount, int bonus) {

		if (critCount == 0)
			notifyQuestOnMissingCombo(player, recipetemplate);

		// morphing has no skill points and grants no experience
		if (!recipetemplate.isMorph())
			rewardCraftXp(player, recipetemplate, bonus);

		int productItemId = recipetemplate.getProductId(critCount);

		ItemService.addItem(player, productItemId, recipetemplate.getQuantity(), true,
			new ItemUpdatePredicate(ItemAddType.CRAFTED_ITEM, ItemUpdateType.INC_ITEM_CRAFT) {

				@Override
				public boolean changeItem(Item item) {
					if (item.getItemTemplate().isWeapon() || item.getItemTemplate().isArmor()) {
						item.setItemCreator(player.getName());
						return true;
					}
					return false;
				}
			});

		ItemTemplate itemTemplate = DataManager.ITEM_DATA.getItemTemplate(productItemId);
		if (itemTemplate.getItemQuality().compareTo(ItemQuality.EPIC) >= 0) {
			PacketSendUtility.broadcastToMap(player.getPosition().getWorldMapInstance(),
				SM_SYSTEM_MESSAGE.STR_MSG_COMBINE_BROADCAST_COMBINE_SUCCESS(player.getName(), itemTemplate.getL10n()));
		}

		if (LoggingConfig.LOG_CRAFT) {
			log.info("Player {} crafted item {} [{}] (count: {}){}", player.getName(), productItemId, itemTemplate.getName(),
				recipetemplate.getQuantity(), critCount > 0 ? " - critical" : "");
		}

		if (recipetemplate.getCraftDelayId() != null) {
			long reuseTimeMillis = System.currentTimeMillis() + recipetemplate.getCraftDelayTime() * 1000;
			player.getCraftCooldowns().put(recipetemplate.getCraftDelayId(), reuseTimeMillis);
		}
	}

	/**
	 * Gives back the few components that survived the failed attempt.
	 */
	public static void failCrafting(Player player, RecipeTemplate recipeTemplate, ComponentsData components) {
		notifyQuestOnMissingCombo(player, recipeTemplate);
		for (Component component : components.getComponent()) {
			int recoveredCount = 0;
			for (int i = 0; i < component.getQuantity(); i++) {
				if (Rnd.chance() < COMPONENT_RECOVERY_CHANCE)
					recoveredCount++;
			}
			if (recoveredCount > 0)
				ItemService.addItem(player, component.getItemId(), recoveredCount, true);
		}
	}

	/**
	 * Limited recipes are quest recipes, the player must get a new one if the attempt didn't yield the combo product the quest asks for.
	 */
	private static void notifyQuestOnMissingCombo(Player player, RecipeTemplate recipeTemplate) {
		ComboProduct comboProduct = recipeTemplate.getComboProduct(1);
		if (recipeTemplate.getMaxProductionCount() != null && comboProduct != null)
			QuestEngine.getInstance().onFailCraft(new QuestEnv(null, player, 0), comboProduct.getItemId());
	}

	@SuppressWarnings("lossy-conversions")
	private static void rewardCraftXp(Player player, RecipeTemplate recipetemplate, int bonus) {
		int skillId = recipetemplate.getSkillId();
		int skillLvl = recipetemplate.getSkillpoint();
		int xpReward = (int) ((0.008 * (skillLvl + 100) * (skillLvl + 100) + 60));
		xpReward = xpReward + (xpReward * bonus / 100); // bonus
		int gainedCraftXp = Rates.SKILL_XP_CRAFTING.calcResult(player, xpReward);
		StatEnum boostStat = StatEnum.getModifier(skillId);
		if (boostStat != null)
			gainedCraftXp *= player.getGameStats().getStat(boostStat, 100).getCurrent() / 100f;
		gainedCraftXp = Math.max(1, gainedCraftXp);

		if (player.getSkillList().addSkillXp(player, skillId, gainedCraftXp, skillLvl)) {
			player.getCommonData().addExp(xpReward, Rates.XP_CRAFTING);
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_CRAFT_SUCCESS_GETEXP());
		} else {
			PacketSendUtility.sendPacket(player,
				SM_SYSTEM_MESSAGE.STR_MSG_DONT_GET_PRODUCTION_EXP(DataManager.SKILL_DATA.getSkillTemplate(skillId).getL10n()));
		}
	}

	public static void startCrafting(Player player, int recipeId, int targetObjId, int craftType, Map<Integer, Long> sendMaterialsData) {
		RecipeTemplate recipeTemplate = DataManager.RECIPE_DATA.getRecipeTemplateById(recipeId);
		if (recipeTemplate == null) {
			AuditLogger.log(player, "tried to craft unknown recipe " + recipeId);
			return;
		}
		ComponentsData components = findComponents(recipeTemplate, sendMaterialsData);
		if (components == null) {
			AuditLogger.log(player, "tried to craft recipe " + recipeTemplate.getId() + " without sending any of its component sets " + sendMaterialsData.keySet());
			return;
		}

		int skillId = recipeTemplate.getSkillId();
		VisibleObject target = player.getKnownList().getObject(targetObjId);

		if (!checkCraft(player, recipeTemplate, skillId, target, craftType, components)) {
			sendCancelCraft(player, skillId, targetObjId);
			return;
		}
		// a production of a limited recipe is used up on craft start, regardless of the result
		player.getRecipeList().decreaseProductionLimit(player, recipeId);
		consumeComponents(player, components);
		if (recipeTemplate.getDp() != null)
			player.getCommonData().addDp(-recipeTemplate.getDp());

		int skillLvlDiff = player.getSkillList().getSkillLevel(skillId) - recipeTemplate.getDifficulty();
		CraftingTask craftingTask = new CraftingTask(player, (StaticObject) target, recipeTemplate, components, skillLvlDiff, craftType == 1 ? 15 : 0);
		player.blockQuitting();
		player.getHotspot().blockUseForTenSeconds();
		craftingTask.start();
	}

	private static boolean checkCraft(Player player, RecipeTemplate recipeTemplate, int skillId, VisibleObject target, int craftType, ComponentsData components) {
		if (player.getInteractionTask() instanceof CraftingTask craftingTask && craftingTask.isInProgress()) {
			return false;
		}

		// morphing dont need static object/npc to use
		if (!recipeTemplate.isMorph()) {
			if (!(target instanceof StaticObject)) {
				AuditLogger.log(player, "tried to craft with incorrect target");
				return false;
			} else if (!PositionUtil.isInRange(player, target, 5, false)) {
				PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_COMBINE_TOO_FAR_FROM_TOOL(target.getObjectTemplate().getL10n()));
				return false;
			}
		}

		if (recipeTemplate.getDp() != null && (player.getCommonData().getDp() < recipeTemplate.getDp())) {
			AuditLogger.log(player, "tried to craft without required DP count");
			return false;
		}

		if (player.isInPlayerMode(PlayerMode.RIDE) || player.isInAnyHide() || PlayerRestrictions.isGlidingOrUsingFlightPath(player)) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_SKILL_CAN_NOT_COMBINE_WHILE_IN_CURRENT_STANCE());
			return false;
		}

		if (player.getInventory().isFull()) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_COMBINE_INVENTORY_IS_FULL());
			return false;
		}

		if (!player.getRecipeList().isRecipePresent(recipeTemplate.getId())) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_COMBINE_CAN_NOT_FIND_RECIPE());
			return false;
		}

		if (recipeTemplate.getCraftDelayId() != null && player.getCraftCooldowns().hasCooldown(recipeTemplate.getCraftDelayId())) {
			// since there's no SM_CRAFT_COOLDOWN (at least we didn't find it yet), we must send some sys message to the player instead of audit logging
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_ITEM_CANT_USE_UNTIL_DELAY_TIME());
			// AuditLogger.log(player, "tried to craft before cooldown expired");
			return false;
		}

		if (!player.getSkillList().isSkillPresent(skillId)) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_COMBINE_CANT_USE(DataManager.SKILL_DATA.getSkillTemplate(skillId).getL10n()));
			return false;
		}

		if (player.getSkillList().getSkillLevel(skillId) < recipeTemplate.getSkillpoint()) {
			PacketSendUtility.sendPacket(player,
				SM_SYSTEM_MESSAGE.STR_COMBINE_OUT_OF_SKILL_POINT(DataManager.SKILL_DATA.getSkillTemplate(skillId).getL10n()));
			return false;
		}

		for (Component component : components.getComponent()) {
			long availableComponentCount = player.getInventory().getItemCountByItemId(component.getItemId());
			if (availableComponentCount < component.getQuantity()) {
				String itemL10n = DataManager.ITEM_DATA.getItemTemplate(component.getItemId()).getL10n();
				if (component.getQuantity() == 1)
					PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_COMBINE_NO_COMPONENT_ITEM_SINGLE(itemL10n));
				else
					PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_COMBINE_NO_COMPONENT_ITEM_MULTIPLE(itemL10n, component.getQuantity()));
				return false;
			}
		}

		if (craftType == 1 && !player.getInventory().decreaseByItemId(getBonusReqItem(skillId), 1)) {
			PacketSendUtility.sendPacket(player,
				SM_SYSTEM_MESSAGE.STR_COMBINE_NO_COMPONENT_ITEM_SINGLE(DataManager.ITEM_DATA.getItemTemplate(getBonusReqItem(skillId)).getL10n()));
			return false;
		}

		return true;
	}

	private static void consumeComponents(Player player, ComponentsData components) {
		for (Component component : components.getComponent())
			player.getInventory().decreaseByItemId(component.getItemId(), component.getQuantity());
	}

	/**
	 * The client doesn't say which component set of the recipe it uses, so the set is matched by its first component in the material list the client
	 * sent.
	 */
	private static ComponentsData findComponents(RecipeTemplate recipeTemplate, Map<Integer, Long> sendMaterialsData) {
		for (ComponentsData componentsData : recipeTemplate.getComponents()) {
			if (sendMaterialsData.containsKey(componentsData.getComponent().getFirst().getItemId()))
				return componentsData;
		}
		return null;
	}

	private static void sendCancelCraft(Player player, int skillId, int targetObjId) {
		PacketSendUtility.broadcastPacket(player, new SM_CRAFT_ANIMATION(player.getObjectId(), targetObjId, 0, 4), true);
		PacketSendUtility.sendPacket(player, new SM_CRAFT_UPDATE(skillId, null, 0, 0, 4, 0, 0));
	}

	private static int getBonusReqItem(int skillId) {
		switch (skillId) {
			case 40001: // Cooking
				return 169401081;
			case 40002: // Weaponsmithing
				return 169401076;
			case 40003: // Armorsmithing
				return 169401077;
			case 40004: // Tailoring
				return 169401078;
			case 40007: // Alchemy
				return 169401080;
			case 40008: // Handicrafting
				return 169401079;
			case 40010: // Menusier
				return 169401082;
		}
		return 0;
	}

}
