package com.aionemu.gameserver.services;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import com.aionemu.gameserver.dao.InventoryDAO;
import com.aionemu.gameserver.model.gameobjects.Item;
import com.aionemu.gameserver.model.gameobjects.Persistable.PersistentState;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.items.storage.Storage;
import com.aionemu.gameserver.model.items.storage.StorageType;
import com.aionemu.gameserver.model.trade.RepurchaseList;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.restrictions.PlayerRestrictions;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.audit.AuditLogger;

/**
 * @author xTz
 */
public class RepurchaseService {

	/**
	 * Retail keeps the last ten items sold to a merchant, oldest first, across all merchants and sales, destroying the oldest when an eleventh is
	 * sold; the client lists the history in the same order. The whole history goes out in one packet, which the client caps at 8192 bytes; an entry
	 * (name, item blob, price) takes 150-310 bytes, so 25 is what fits. Retail keeps 10.
	 */
	private static final int SELL_HISTORY_SIZE = 25;

	private final Map<Integer, List<Item>> repurchaseItems = new ConcurrentHashMap<>();

	private RepurchaseService() {
	}

	/**
	 * Adds sales already saved at {@link StorageType#REPURCHASE} to the buy-back history and destroys the items that no longer fit, under the
	 * player's item save lock.
	 */
	public void addRepurchaseItems(Player player, List<Item> items) {
		List<Item> history = new ArrayList<>(repurchaseItems.getOrDefault(player.getObjectId(), List.of()));
		history.addAll(items);
		int evictedCount = Math.max(0, history.size() - SELL_HISTORY_SIZE);
		List<Item> evicted = evictedCount == 0 ? List.of() : new ArrayList<>(history.subList(0, evictedCount));
		repurchaseItems.put(player.getObjectId(), List.copyOf(history.subList(evictedCount, history.size())));
		deleteItems(player, evicted);
	}

	/**
	 * Delete all repurchase items for this player
	 */
	public void removeRepurchaseItems(Player player) {
		synchronized (player.getItemSaveLock()) {
			List<Item> items = repurchaseItems.remove(player.getObjectId());
			if (items != null)
				deleteItems(player, items);
		}
	}

	public List<Item> getRepurchaseItems(int playerObjectId) {
		return repurchaseItems.getOrDefault(playerObjectId, List.of());
	}

	public boolean canRepurchase(Player player, int itemObjectId) {
		return getRepurchaseItems(player.getObjectId()).stream().anyMatch(item -> item.getObjectId() == itemObjectId);
	}

	public void repurchaseFromShop(Player player, RepurchaseList repurchaseList) {
		if (!PlayerRestrictions.canTrade(player))
			return;
		synchronized (player.getItemSaveLock()) {
			List<Item> history = repurchaseItems.get(player.getObjectId());
			if (history == null)
				return;
			List<Item> remaining = new ArrayList<>(history);
			Storage inventory = player.getInventory();
			for (int itemObjectId : repurchaseList.getRepurchaseItems()) {
				Item item = remaining.stream().filter(candidate -> candidate.getObjectId() == itemObjectId).findAny().orElse(null);
				if (item == null)
					continue;
				if (inventory.isFull(item.getItemTemplate().getExtraInventoryId())) {
					PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_MSG_DICE_INVEN_ERROR());
					break;
				}
				if (inventory.getKinah() < item.getRepurchasePrice()) {
					AuditLogger.log(player, "tried to repurchase item " + item.getItemId() + ", count: " + item.getItemCount() + " without kinah");
					continue;
				}

				if (inventory.repurchase(player, item))
					remaining.remove(item);
			}
			if (remaining.isEmpty())
				repurchaseItems.remove(player.getObjectId());
			else
				repurchaseItems.put(player.getObjectId(), List.copyOf(remaining));
		}
	}

	private void deleteItems(Player player, Collection<Item> items) {
		if (items.isEmpty())
			return;
		List<Item> toDelete = new ArrayList<>(items);
		for (Item item : toDelete)
			item.setPersistentState(PersistentState.DELETED);
		if (!InventoryDAO.storeAtomically(toDelete, player.getObjectId())) {
			Storage inventory = player.getInventory();
			synchronized (inventory) {
				inventory.getDeletedItems().addAll(toDelete);
				inventory.setPersistentState(PersistentState.UPDATE_REQUIRED);
			}
		}
	}

	public static RepurchaseService getInstance() {
		return SingletonHolder.INSTANCE;
	}

	private static class SingletonHolder {

		protected static final RepurchaseService INSTANCE = new RepurchaseService();
	}

}
