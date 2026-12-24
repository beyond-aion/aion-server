package com.aionemu.gameserver.services.craft;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;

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
import com.aionemu.gameserver.model.templates.item.ItemQuality;
import com.aionemu.gameserver.model.templates.item.ItemTemplate;
import com.aionemu.gameserver.model.templates.item.enums.ItemGroup;
import com.aionemu.gameserver.model.templates.recipe.ComboProduct;
import com.aionemu.gameserver.model.templates.recipe.Component;
import com.aionemu.gameserver.model.templates.recipe.ComponentsData;
import com.aionemu.gameserver.model.templates.recipe.RecipeTemplate;
import com.aionemu.gameserver.network.aion.serverpackets.SM_CRAFT_ANIMATION;
import com.aionemu.gameserver.network.aion.serverpackets.SM_CRAFT_ANIMATION.Animation;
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
	private static final int SKILL_EXP_BOOST = 30;
	private static final int MAX_FAILURE_EXP_SKILL_LVL = 40; // failures only teach beginners

	public static void finishCrafting(Player player, RecipeTemplate recipetemplate, int critCount, int skillLvlDiff, VisibleObject tool, int bonus) {

		if (critCount == 0)
			notifyQuestOnMissingCombo(player, recipetemplate);

		rewardExp(player, recipetemplate, skillLvlDiff, tool, bonus);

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

	/**
	 * @param skillLvlDiff
	 *          skill level at the start of the crafting minus the difficulty of the recipe
	 */
	public static void rewardSkillExp(Player player, RecipeTemplate recipeTemplate, int skillLvlDiff, int bonus, boolean success) {
		if (recipeTemplate.isMorph()) // morphing has no skill points
			return;
		int skillId = recipeTemplate.getSkillId();
		int skillLvl = recipeTemplate.getDifficulty() + skillLvlDiff;
		if (success && skillLvl >= 500 && recipeTemplate.getSkillpoint() < 500) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_MSG_DONT_GET_COMBINE_EXP_GRAND_MASTER());
		} else if (skillLvl >= 400 && recipeTemplate.getSkillpoint() < 400) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_MSG_DONT_GET_COMBINE_EXP());
		} else if (success && ProfessionExpService.isTooEasy(skillLvlDiff)) {
			PacketSendUtility.sendPacket(player,
				SM_SYSTEM_MESSAGE.STR_MSG_DONT_GET_PRODUCTION_EXP(DataManager.SKILL_DATA.getSkillTemplate(skillId).getL10n()));
		} else if (success) {
			ProfessionExpService.addSkillExp(player, skillId, ProfessionExpService.rollSkillExp(skillLvlDiff, 100), bonus, Rates.SKILL_XP_CRAFTING);
		} else if (skillLvl <= recipeTemplate.getDifficulty() / 10 + MAX_FAILURE_EXP_SKILL_LVL) {
			ProfessionExpService.addSkillExp(player, skillId, ProfessionExpService.MIN_SKILL_EXP, bonus, Rates.SKILL_XP_CRAFTING);
		}
	}

	private static void rewardExp(Player player, RecipeTemplate recipeTemplate, int skillLvlDiff, VisibleObject tool, int bonus) {
		if (recipeTemplate.isMorph() || ProfessionExpService.isTooEasy(skillLvlDiff))
			return;
		int difficulty = recipeTemplate.getDifficulty();
		player.getCommonData().addExp(ProfessionExpService.calculateCraftingExp(difficulty, difficulty + skillLvlDiff), Rates.XP_CRAFTING);
		if (bonus > 0)
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_COMBINE_EXP_BOOST_SUCCEEDED(tool.getObjectTemplate().getL10n()));
		PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_CRAFT_SUCCESS_GETEXP());
	}

	public static void startCrafting(Player player, int recipeId, int toolObjectId, boolean isBoosted, Set<Integer> materialItemIds) {
		RecipeTemplate recipeTemplate = DataManager.RECIPE_DATA.getRecipeTemplateById(recipeId);
		if (recipeTemplate == null) {
			AuditLogger.log(player, "tried to craft unknown recipe " + recipeId);
			return;
		}
		ComponentsData components = findComponents(recipeTemplate, materialItemIds);
		if (components == null) {
			AuditLogger.log(player, "tried to craft recipe " + recipeTemplate.getId() + " without sending any of its component sets " + materialItemIds);
			return;
		}

		int skillId = recipeTemplate.getSkillId();
		VisibleObject target = player.getKnownList().getObject(toolObjectId);

		Map<Integer, Integer> requiredItems = getRequiredItems(components, isBoosted ? getBonusReqItem(skillId) : 0);
		if (!checkCraft(player, recipeTemplate, skillId, target, isBoosted, requiredItems)) {
			sendCancelCraft(player, skillId, toolObjectId);
			return;
		}
		// a production of a limited recipe is used up on craft start, regardless of the result
		player.getRecipeList().decreaseProductionLimit(player, recipeId);
		// another thread (e.g. an exchange) can take the components after they were checked
		if (!player.getInventory().decreaseByItemIds(player, requiredItems)) {
			sendCancelCraft(player, skillId, toolObjectId);
			return;
		}
		if (recipeTemplate.getDp() != null)
			player.getCommonData().addDp(-recipeTemplate.getDp());

		int skillLvlDiff = player.getSkillList().getSkillLevel(skillId) - recipeTemplate.getDifficulty();
		int bonus = isBoosted ? SKILL_EXP_BOOST : 0;
		StaticObject tool = recipeTemplate.isMorph() ? null : (StaticObject) target;
		CraftingTask craftingTask = new CraftingTask(player, tool, recipeTemplate, components, skillLvlDiff, bonus);
		player.blockQuitting();
		player.getHotspot().blockUseForTenSeconds();
		craftingTask.start();
	}

	private static boolean checkCraft(Player player, RecipeTemplate recipeTemplate, int skillId, VisibleObject target, boolean isBoosted,
		Map<Integer, Integer> requiredItems) {
		if (player.isDead())
			return false;

		if (player.getInteractionTask() instanceof CraftingTask craftingTask && craftingTask.isInProgress()) {
			return false;
		}

		// morphing dont need static object/npc to use
		if (recipeTemplate.isMorph()) {
			if (isBoosted) {
				AuditLogger.log(player, "tried to boost morphing");
				return false;
			}
		} else {
			if (!(target instanceof StaticObject) || getToolSkillId(target.getObjectTemplate().getTemplateId()) != skillId) {
				AuditLogger.log(player, "tried to craft recipe " + recipeTemplate.getId() + " with incorrect target " + target);
				return false;
			} else if (isBoosted != isBoostTool(target)) {
				PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_COMBINE_DISABLE_ABNORMAL_TOOL());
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

		for (Entry<Integer, Integer> requiredItem : requiredItems.entrySet()) {
			int count = requiredItem.getValue();
			if (player.getInventory().getItemCountByItemId(requiredItem.getKey()) < count) {
				String itemL10n = DataManager.ITEM_DATA.getItemTemplate(requiredItem.getKey()).getL10n();
				if (count == 1)
					PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_COMBINE_NO_COMPONENT_ITEM_SINGLE(itemL10n));
				else
					PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_COMBINE_NO_COMPONENT_ITEM_MULTIPLE(itemL10n, count));
				return false;
			}
		}

		return true;
	}

	/**
	 * @return The count of each item the crafting uses up. A set can list the same item more than once, so the counts must be summed up before
	 *         comparing them with the inventory.
	 */
	static Map<Integer, Integer> getRequiredItems(ComponentsData components, int boostItemId) {
		Map<Integer, Integer> requiredItems = new LinkedHashMap<>();
		for (Component component : components.getComponent())
			requiredItems.merge(component.getItemId(), component.getQuantity(), Integer::sum);
		if (boostItemId != 0)
			requiredItems.merge(boostItemId, 1, Integer::sum);
		return requiredItems;
	}

	/**
	 * The client doesn't say which component set of the recipe it uses, but it sends all items of the set.
	 */
	static ComponentsData findComponents(RecipeTemplate recipeTemplate, Set<Integer> materialItemIds) {
		for (ComponentsData componentsData : recipeTemplate.getComponents()) {
			if (componentsData.getComponent().stream().allMatch(component -> materialItemIds.contains(component.getItemId())))
				return componentsData;
		}
		return null;
	}

	private static void sendCancelCraft(Player player, int skillId, int targetObjId) {
		PacketSendUtility.broadcastPacket(player, new SM_CRAFT_ANIMATION(player.getObjectId(), targetObjId, 0, Animation.CANCEL), true);
		PacketSendUtility.sendPacket(player, new SM_CRAFT_UPDATE(skillId));
	}

	private static boolean isBoostTool(VisibleObject tool) {
		return tool.getObjectTemplate() instanceof ItemTemplate template && template.getItemGroup() == ItemGroup.CRAFT_BOOST;
	}

	/**
	 * @return The crafting skill the tool is made for, 0 if the object is no crafting tool
	 */
	static int getToolSkillId(int toolTemplateId) {
		return switch (toolTemplateId) {
			case 150000009, 150000017, 150000025, 150000032 -> 40001; // Cooking
			case 150000011, 150000019, 150000027, 150000034 -> 40002; // Weaponsmithing
			case 150000010, 150000018, 150000026, 150000033 -> 40003; // Armorsmithing
			case 150000015, 150000022, 150000030, 150000037 -> 40004; // Tailoring
			case 150000013, 150000021, 150000029, 150000036 -> 40007; // Alchemy
			case 150000012, 150000020, 150000028, 150000035 -> 40008; // Handicrafting
			case 150000023, 150000024, 150000031, 150000038 -> 40010; // Menusier
			default -> 0;
		};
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
