package com.aionemu.gameserver.model.stats.listeners;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.enchants.TemperingEffect;
import com.aionemu.gameserver.model.gameobjects.Item;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.items.IdianStone;
import com.aionemu.gameserver.model.items.ItemSlot;
import com.aionemu.gameserver.model.items.ManaStone;
import com.aionemu.gameserver.model.items.RandomBonusEffect;
import com.aionemu.gameserver.model.stats.calc.functions.StatAddFunction;
import com.aionemu.gameserver.model.stats.calc.functions.StatFunction;
import com.aionemu.gameserver.model.stats.container.CreatureGameStats;
import com.aionemu.gameserver.model.stats.container.StatEnum;
import com.aionemu.gameserver.model.templates.item.BonusApply;
import com.aionemu.gameserver.model.templates.item.ItemTemplate;
import com.aionemu.gameserver.model.templates.item.WeaponStats;
import com.aionemu.gameserver.model.templates.item.enums.ItemGroup;
import com.aionemu.gameserver.model.templates.itemset.FullBonus;
import com.aionemu.gameserver.model.templates.itemset.ItemSetTemplate;
import com.aionemu.gameserver.model.templates.itemset.PartBonus;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SKILL_COOLDOWN;
import com.aionemu.gameserver.services.EnchantService;
import com.aionemu.gameserver.services.QuestService;
import com.aionemu.gameserver.services.SkillLearnService;
import com.aionemu.gameserver.skillengine.model.SkillTemplate;
import com.aionemu.gameserver.utils.PacketSendUtility;

/**
 * @author xavier, Wakizashi
 */
public class ItemEquipmentListener {

	public static void onItemEquipment(Item item, Player owner) {
		owner.getController().cancelUseItem();
		clearInventoryBonus(owner, item);
		ItemTemplate itemTemplate = item.getItemTemplate();

		addItemStats(item, owner.getGameStats());

		if (itemTemplate.isItemSet())
			recalculateItemSet(itemTemplate.getItemSet(), owner);
		if (item.hasManaStones())
			addStonesStats(item, item.getItemStones(), owner.getGameStats());
		if (item.hasFusionStones())
			addStonesStats(item, item.getFusionStones(), owner.getGameStats());

		IdianStone idianStone = item.getIdianStone();
		if (idianStone != null)
			idianStone.onEquip(owner, item.getEquipmentSlot());

		if (item.getBuffSkill() != 0) {
			SkillTemplate buffSkill = DataManager.SKILL_DATA.getSkillTemplate(item.getBuffSkill());
			SkillLearnService.learnTemporarySkill(owner, item.getBuffSkill(), 1);
			long oldCooldown = owner.getSkillCoolDown(buffSkill.getCooldownId());
			long newCooldown = Math.max(oldCooldown, System.currentTimeMillis() + 15_000L);
			owner.setSkillCoolDown(buffSkill.getCooldownId(), newCooldown);
			PacketSendUtility.sendPacket(owner, new SM_SKILL_COOLDOWN(buffSkill.getSkillId(), newCooldown));
		}
		forEachBonusStats(bonusStats -> bonusStats.applyEffect(owner), item.getBonusStatsEffect(), item.getFusionedItemBonusStatsEffect());
		if (item.getConditioningInfo() != null) {
			owner.getObserveController().addObserver(item.getConditioningInfo());
			item.getConditioningInfo().setPlayer(owner);
		}
		if (item.getEnchantLevel() > 0)
			EnchantService.applyEnchantEffect(item, owner, item.getEnchantLevel());
		if (item.getTempering() > 0)
			TemperingEffect.apply(owner, item);
		owner.getGameStats().updateArmorMasteryStats(owner.getEquipment().getEquippedItems());
		QuestService.onAcquireConditionItemChanged(owner, item);
	}

	private static void forEachBonusStats(Consumer<RandomBonusEffect> action, RandomBonusEffect... bonusStatsEffects) {
		for (RandomBonusEffect bonusStats : bonusStatsEffects)
			if (bonusStats != null)
				action.accept(bonusStats);
	}

	public static void onItemUnequipment(Item item, Player owner) {
		owner.getController().cancelUseItem();

		ItemTemplate itemTemplate = item.getItemTemplate();
		// Check if belongs to ItemSet
		if (itemTemplate.isItemSet())
			recalculateItemSet(itemTemplate.getItemSet(), owner);

		owner.getGameStats().endEffect(item);

		if (item.hasManaStones())
			removeStoneStats(item.getItemStones(), owner.getGameStats());

		if (item.hasFusionStones())
			removeStoneStats(item.getFusionStones(), owner.getGameStats());

		if (item.getConditioningInfo() != null) {
			owner.getObserveController().removeObserver(item.getConditioningInfo());
			item.getConditioningInfo().setPlayer(null);
		}
		IdianStone idianStone = item.getIdianStone();
		if (idianStone != null)
			idianStone.onUnEquip(owner);
		forEachBonusStats(bonusStats -> bonusStats.endEffect(owner), item.getBonusStatsEffect(), item.getFusionedItemBonusStatsEffect());
		if (item.getEnchantEffect() != null) {
			item.getEnchantEffect().endEffect(owner);
			item.setEnchantEffect(null);
		}
		if (item.getTemperingEffect() != null) {
			item.getTemperingEffect().endEffect(owner);
			item.setTemperingEffect(null);
		}
		if (item.getBuffSkill() != 0)
			SkillLearnService.removeSkill(owner, item.getBuffSkill());
		owner.getGameStats().updateArmorMasteryStats(owner.getEquipment().getEquippedItems());
		refreshInventoryBonus(owner, item);
		QuestService.onAcquireConditionItemChanged(owner, item);
	}

	/**
	 * Applies the bonus attributes of an item that grants them while it is carried in the inventory, or removes them.
	 */
	public static void refreshInventoryBonus(Player player, Item item) {
		if (item.isEquipped())
			return;
		clearInventoryBonus(player, item);
		if (item.getItemTemplate().getBonusApply() != BonusApply.INVENTORY || item.getItemTemplate().getItemSlot() == 0)
			return;
		List<StatFunction> modifiers = item.getItemTemplate().getModifiers();
		if (modifiers == null)
			return;
		List<StatFunction> bonuses = modifiers.stream().filter(m -> m.isBonus() && !m.hasConditions()).toList();
		if (!bonuses.isEmpty())
			player.getGameStats().addEffect(item, bonuses);
	}

	public static void onRemovedFromInventory(Player player, Item item) {
		clearInventoryBonus(player, item);
		QuestService.onAcquireConditionItemChanged(player, item);
	}

	private static void clearInventoryBonus(Player player, Item item) {
		player.getGameStats().endEffect(item);
	}

	private static void addItemStats(Item item, CreatureGameStats<?> cgs) {
		List<StatFunction> modifiersToApply;
		if ((item.getEquipmentSlot() & ItemSlot.MAIN_OR_SUB.getSlotIdMask()) != 0)
			modifiersToApply = getWeaponModifiers(item);
		else
			modifiersToApply = item.getItemTemplate().getModifiers();
		if (modifiersToApply != null)
			cgs.addEffect(item, modifiersToApply);
	}

	private static List<StatFunction> getWeaponModifiers(Item item) {
		List<StatFunction> modifiersToApply = new ArrayList<>();
		addApplicableWeaponModifiers(item.getItemTemplate().getModifiers(), modifiersToApply);
		if (item.hasFusionedItem()) {
			ItemTemplate fusionedItemTemplate = item.getFusionedItemTemplate();
			List<StatFunction> fusedModifiers = new ArrayList<>();
			addApplicableWeaponModifiers(fusionedItemTemplate.getModifiers(), fusedModifiers);
			fusedModifiers.removeIf(StatFunction::isHiddenPvpRatio);
			modifiersToApply.addAll(fusedModifiers);

			// add 10% of Magic Boost and Attack
			WeaponStats weaponStats = fusionedItemTemplate.getWeaponStats();
			if (weaponStats != null) {
				int boostMagicalSkill = (int) (0.1f * weaponStats.getBoostMagicalSkill());
				int attack = (int) (0.1f * weaponStats.getMeanDamage());
				ItemGroup weaponType = fusionedItemTemplate.getItemGroup();
				if (weaponType == ItemGroup.ORB || weaponType == ItemGroup.STAFF || weaponType == ItemGroup.SPELLBOOK || weaponType == ItemGroup.GUN
					|| weaponType == ItemGroup.CANNON || weaponType == ItemGroup.HARP || weaponType == ItemGroup.KEYBLADE) {
					modifiersToApply.add(new StatAddFunction(StatEnum.BOOST_MAGICAL_SKILL, boostMagicalSkill, false));
				}
				modifiersToApply.add(new StatAddFunction(
					item.getItemTemplate().getAttackType().isMagical() ? StatEnum.MAGICAL_ATTACK : StatEnum.PHYSICAL_ATTACK, attack, false));
			}
		}
		return modifiersToApply;
	}

	private static void addApplicableWeaponModifiers(List<StatFunction> itemModifiers, List<StatFunction> targetModifiers) {
		if (itemModifiers != null)
			itemModifiers.stream().filter(ItemEquipmentListener::isApplicableWeaponModifier).forEach(targetModifiers::add);
	}

	private static boolean isApplicableWeaponModifier(StatFunction statFunction) {
		return switch (statFunction.getName()) {
			case ATTACK_SPEED, PVP_ATTACK_RATIO, BOOST_CASTING_TIME -> false;
			default -> true;
		};
	}

	private static void recalculateItemSet(ItemSetTemplate itemSetTemplate, Player player) {
		if (itemSetTemplate == null)
			return;

		// TODO quite
		player.getGameStats().endEffect(itemSetTemplate);
		// 1.- Check equipment for items already equip with this itemSetTemplate id
		int itemSetPartsEquipped = player.getEquipment().itemSetPartsEquipped(itemSetTemplate.getId());

		// 2.- Check Item Set Parts and add effects one by one if not done already
		for (PartBonus itempartbonus : itemSetTemplate.getPartbonus())
			if (itempartbonus.getCount() <= itemSetPartsEquipped)
				player.getGameStats().addEffect(itemSetTemplate, itempartbonus.getModifiers());

		// 3.- Finally check if all items are applied and set the full bonus if not already applied
		FullBonus fullbonus = itemSetTemplate.getFullbonus();
		if (fullbonus != null && itemSetPartsEquipped == fullbonus.getCount()) {
			// Add the full bonus with index = total parts + 1 to avoid confusion with part bonus equal to number of
			// objects
			player.getGameStats().addEffect(itemSetTemplate, fullbonus.getModifiers());
		}
	}

	private static void addStonesStats(Item item, Set<? extends ManaStone> itemStones, CreatureGameStats<?> cgs) {
		if (itemStones == null || itemStones.isEmpty())
			return;
		for (ManaStone stone : itemStones)
			addStoneStats(item, stone, cgs);
	}

	public static void addStoneStats(Item item, ManaStone stone, CreatureGameStats<?> cgs) {
		if (stone == null || stone.getModifiers() == null)
			return;
		cgs.addEffect(stone, stone.getModifiers());
	}

	public static void removeStoneStats(Set<? extends ManaStone> itemStones, CreatureGameStats<?> cgs) {
		if (itemStones == null || itemStones.isEmpty())
			return;
		for (ManaStone stone : itemStones) {
			List<StatFunction> modifiers = stone.getModifiers();
			if (modifiers != null)
				cgs.endEffect(stone);
		}
	}

}
