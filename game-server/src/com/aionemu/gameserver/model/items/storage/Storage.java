package com.aionemu.gameserver.model.items.storage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.configs.main.LoggingConfig;
import com.aionemu.gameserver.dao.InventoryDAO;
import com.aionemu.gameserver.dao.ItemStoneListDAO;
import com.aionemu.gameserver.model.gameobjects.Item;
import com.aionemu.gameserver.model.gameobjects.Letter;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.items.ItemId;
import com.aionemu.gameserver.model.templates.item.ItemTemplate;
import com.aionemu.gameserver.questEngine.QuestEngine;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.services.item.ItemFactory;
import com.aionemu.gameserver.services.item.ItemPacketService;
import com.aionemu.gameserver.services.item.ItemPacketService.ItemAddType;
import com.aionemu.gameserver.services.item.ItemPacketService.ItemDeleteType;
import com.aionemu.gameserver.services.item.ItemPacketService.ItemUpdateType;
import com.aionemu.gameserver.services.item.ItemService;
import com.aionemu.gameserver.taskmanager.tasks.ExpireTimerTask;
import com.aionemu.gameserver.utils.idfactory.IDFactory;

/**
 * @author KID, ATracer
 */
public abstract class Storage implements IStorage {

	private static final Logger log = LoggerFactory.getLogger("ITEM_LOG");
	private ItemStorage itemStorage;
	private Item kinahItem;
	private StorageType storageType;
	private Queue<Item> deletedItems;
	/**
	 * Can be of 2 types: UPDATED and UPDATE_REQUIRED
	 */
	private PersistentState persistentState = PersistentState.UPDATED;

	public Storage(StorageType storageType) {
		this(storageType, true);
	}

	public Storage(StorageType storageType, boolean withDeletedItems) {
		itemStorage = new ItemStorage(storageType);
		this.storageType = storageType;
		if (withDeletedItems)
			this.deletedItems = new ConcurrentLinkedQueue<>();
	}

	@Override
	public synchronized long getKinah() {
		return kinahItem == null ? 0 : kinahItem.getItemCount();
	}

	@Override
	public synchronized Item getKinahItem() {
		return kinahItem;
	}

	@Override
	public StorageType getStorageType() {
		return storageType;
	}

	/*
	 * Other players' threads change this storage too (trade partners, loot winners, private store buyers), so its state changes under this
	 * instance's monitor, one operation at a time. Packets, logs and quest events follow after the monitor was released: they may reach other
	 * storages, whose monitors must never be taken while holding this one.
	 */
	void increaseKinah(long amount, Player actor) {
		increaseKinah(amount, ItemUpdateType.INC_KINAH_COLLECT, actor);
	}

	void increaseKinah(long amount, ItemUpdateType updateType, Player actor) {
		Item createdKinahItem = null;
		Item kinah;
		synchronized (this) {
			if (kinahItem == null) {
				createdKinahItem = ItemFactory.newItem(ItemId.KINAH, 0);
				putLocked(createdKinahItem);
			}
			kinah = kinahItem;
			if (amount > 0)
				increaseItemCountLocked(kinah, amount);
		}
		if (createdKinahItem != null)
			onAdded(createdKinahItem, ItemService.DEFAULT_UPDATE_PREDICATE.getAddType(), actor);
		if (amount > 0 && actor != null)
			ItemPacketService.sendItemPacket(actor, storageType, kinah, updateType);
	}

	/**
	 * Decrease kinah by {@code amount} but check first that its enough in storage
	 * 
	 * @return true if decrease was successful
	 */
	boolean tryDecreaseKinah(long amount, Player actor) {
		return tryDecreaseKinah(amount, ItemUpdateType.DEC_KINAH_BUY, actor);
	}

	boolean tryDecreaseKinah(long amount, ItemUpdateType updateType, Player actor) {
		Item kinah;
		synchronized (this) {
			if (getKinah() < amount)
				return false;
			kinah = kinahItem;
			if (amount > 0)
				decreaseItemCountLocked(kinah, amount);
		}
		if (amount > 0)
			ItemPacketService.sendItemPacket(actor, storageType, kinah, updateType);
		return true;
	}

	/**
	 * just decrease kinah without any checks
	 */
	void decreaseKinah(long amount, Player actor) {
		decreaseKinah(amount, ItemUpdateType.DEC_KINAH_BUY, actor);
	}

	void decreaseKinah(long amount, ItemUpdateType updateType, Player actor) {
		if (amount > 0)
			decreaseItemCount(getKinahItem(), amount, updateType, actor);
	}

	long increaseItemCount(Item item, long count, Player actor) {
		return increaseItemCount(item, count, ItemUpdateType.DEC_ITEM_USE, actor);
	}

	/**
	 * increase item count and return left count
	 */
	long increaseItemCount(Item item, long count, ItemUpdateType updateType, Player actor) {
		long leftCount;
		synchronized (this) {
			leftCount = increaseItemCountLocked(item, count);
		}
		if (actor != null)
			ItemPacketService.sendItemPacket(actor, storageType, item, updateType);
		return leftCount;
	}

	private long increaseItemCountLocked(Item item, long count) {
		long leftCount = item.increaseItemCount(count);
		setPersistentState(PersistentState.UPDATE_REQUIRED);
		return leftCount;
	}

	long decreaseItemCount(Item item, long count, Player actor) {
		return decreaseItemCount(item, count, ItemUpdateType.DEC_ITEM_USE, actor);
	}

	/**
	 * decrease item count and return left count
	 */
	long decreaseItemCount(Item item, long count, ItemUpdateType updateType, Player actor) {
		return decreaseItemCount(item, count, updateType, null, actor);
	}

	long decreaseItemCount(Item item, long count, ItemUpdateType updateType, QuestStatus questStatus, Player actor) {
		if (item == null)
			return 0;

		ItemDeleteType deleteType = questStatus != null ? ItemDeleteType.fromQuestStatus(questStatus) : ItemDeleteType.fromUpdateType(updateType);
		long leftCount;
		boolean used, deleted = false;
		synchronized (this) {
			leftCount = decreaseItemCountLocked(item, count);
			used = item.getItemCount() <= 0 && !item.getItemTemplate().isKinah();
			if (used)
				deleted = deleteLocked(item);
		}
		if (deleted)
			onDeleted(item, deleteType, actor);
		else if (!used)
			ItemPacketService.sendItemPacket(actor, storageType, item, updateType);
		return leftCount;
	}

	private long decreaseItemCountLocked(Item item, long count) {
		long leftCount = item.decreaseItemCount(count);
		setPersistentState(PersistentState.UPDATE_REQUIRED);
		return leftCount;
	}

	/**
	 * This method should be called only for new items added to inventory (loading from DB) If item is equiped - will be put to equipment if item is
	 * unequiped - will be put to default bag for now Kinah is stored separately as it will be used frequently
	 */
	@Override
	public synchronized void onLoadHandler(Item item) {
		if (item.getItemTemplate().isKinah())
			kinahItem = item;
		else
			itemStorage.putItem(item);
	}

	Item add(Item item, Player actor) {
		return add(item, ItemService.DEFAULT_UPDATE_PREDICATE.getAddType(), actor);
	}

	Item add(Item item, ItemAddType addType, Player actor) {
		synchronized (this) {
			if (!putLocked(item))
				return null;
		}
		onAdded(item, addType, actor);
		return item;
	}

	private boolean putLocked(Item item) {
		if (item.getItemTemplate().isKinah()) {
			this.kinahItem = item;
		} else if (!itemStorage.putItem(item)) {
			return false;
		}
		item.setItemLocation(storageType.getId());
		setPersistentState(PersistentState.UPDATE_REQUIRED);
		return true;
	}

	private void onAdded(Item item, ItemAddType addType, Player actor) {
		if (actor != null) {
			ItemPacketService.sendStorageUpdatePacket(actor, storageType, item, addType);
			if (storageType == StorageType.CUBE)
				QuestEngine.getInstance().onItemGet(actor, item.getItemId());
		}
	}

	/**
	 * used only for character transfers
	 */
	public synchronized Item add_CharacterTransfer(Item item) {
		return putLocked(item) ? item : null;
	}

	// a bit misleading name - but looks like its used only for equipment
	Item put(Item item, Player actor) {
		synchronized (this) {
			if (!itemStorage.putItem(item))
				return null;
			item.setItemLocation(storageType.getId());
			setPersistentState(PersistentState.UPDATE_REQUIRED);
		}
		ItemPacketService.sendItemUpdatePacket(actor, storageType, item, ItemUpdateType.EQUIP_UNEQUIP);
		return item;
	}

	/**
	 * Remove item from storage without changing its state
	 */
	@Override
	public synchronized Item remove(Item item) {
		return itemStorage.getItemByObjId(item.getObjectId()) == item ? itemStorage.removeItem(item.getObjectId()) : null;
	}

	/**
	 * Delete item from storage and mark for DB update
	 */
	Item delete(Item item, Player actor) {
		return delete(item, ItemDeleteType.DEFAULT, actor);
	}

	/**
	 * Delete item from storage and mark for DB update
	 */
	Item delete(Item item, ItemDeleteType deleteType, Player actor) {
		boolean deleted;
		synchronized (this) {
			deleted = deleteLocked(item);
		}
		if (!deleted)
			return null;
		onDeleted(item, deleteType, actor);
		return item;
	}

	private boolean deleteLocked(Item item) {
		if (remove(item) == null)
			return false;
		item.setPersistentState(PersistentState.DELETED);
		deletedItems.add(item);
		setPersistentState(PersistentState.UPDATE_REQUIRED);
		return true;
	}

	private void onDeleted(Item item, ItemDeleteType deleteType, Player actor) {
		ItemPacketService.sendItemDeletePacket(actor, StorageType.getStorageTypeById(item.getItemLocation()), item, deleteType);
		if (LoggingConfig.LOG_ITEM && !item.getItemTemplate().isKinah() && item.getItemCount() > 0) {
			String name = (item.getEnchantLevel() > 0 ? "+" + item.getEnchantLevel() + " " : "") + item.getItemName();
			log.info("Deleted {} {} from {} (count: {}) (deletion type: {})", item.getItemId(), name, actor, item.getItemCount(), deleteType);
		}
		QuestEngine.getInstance().onItemRemoved(actor, item.getItemId());
	}

	private void onMovedOut(Item item, Player actor, ItemDeleteType deleteType) {
		ItemPacketService.sendItemDeletePacket(actor, storageType, item, deleteType);
		if (LoggingConfig.LOG_ITEM && !item.getItemTemplate().isKinah() && item.getItemCount() > 0) {
			String name = (item.getEnchantLevel() > 0 ? "+" + item.getEnchantLevel() + " " : "") + item.getItemName();
			log.info("Moved {} {} out of {} (count: {}) ({}), keeping its database row", item.getItemId(), name, actor, item.getItemCount(),
				deleteType);
		}
		QuestEngine.getInstance().onItemRemoved(actor, item.getItemId());
	}

	public record ShopSale(Item item, long count, long reward) {}

	private record SoldEntry(Item item, Item sold, long oldCount, PersistentState oldState, long reward, boolean wholeStack, boolean keepForRepurchase) {}

	/**
	 * Moves a batch of shop sales out of the cube in one transaction. Only the last {@code maxRepurchaseHistory} entries are moved to
	 * {@link StorageType#REPURCHASE}; older ones are deleted directly. The caller holds the player's item save lock through publication of the
	 * buy-back list.
	 */
	public List<Item> sellToShop(Player seller, List<ShopSale> sales, int maxRepurchaseHistory) {
		if (sales.isEmpty())
			return List.of();
		List<SoldEntry> entries = new ArrayList<>(sales.size());
		List<Item> repurchaseItems = new ArrayList<>(Math.min(sales.size(), maxRepurchaseHistory));
		KinahCredit kinahCredit;
		synchronized (this) {
			for (ShopSale sale : sales) {
				Item item = sale.item();
				if (sale.count() <= 0 || sale.reward() < 0 || getItemByObjId(item.getObjectId()) != item || sale.count() > item.getItemCount())
					return null;
			}
			int keepFrom = Math.max(0, sales.size() - maxRepurchaseHistory);
			List<Item> changedItems = new ArrayList<>(sales.size() + 1);
			long totalReward = 0;
			for (int i = 0; i < sales.size(); i++) {
				ShopSale sale = sales.get(i);
				Item item = sale.item();
				long oldCount = item.getItemCount();
				PersistentState oldState = item.getPersistentState();
				boolean wholeStack = sale.count() == oldCount;
				boolean keep = i >= keepFrom;
				Item sold = null;
				if (wholeStack) {
					remove(item);
					if (keep) {
						sold = item;
						sold.setItemLocation(StorageType.REPURCHASE.getId());
					} else
						item.setPersistentState(PersistentState.DELETED);
					changedItems.add(item);
				} else {
					item.setItemCount(oldCount - sale.count());
					changedItems.add(item);
					if (keep) {
						sold = ItemFactory.newItem(item.getItemId(), sale.count());
						sold.setExpireTime(item.getExpireTime());
						sold.setItemLocation(StorageType.REPURCHASE.getId());
						changedItems.add(sold);
					}
				}
				if (sold != null)
					repurchaseItems.add(sold);
				entries.add(new SoldEntry(item, sold, oldCount, oldState, sale.reward(), wholeStack, keep));
				totalReward += Math.min(Long.MAX_VALUE - totalReward, sale.reward());
			}
			kinahCredit = creditKinahLocked(totalReward);
			if (kinahCredit.touched())
				changedItems.add(kinahCredit.item());
			if (!InventoryDAO.storeAtomically(changedItems, seller.getObjectId())) {
				restoreKinahLocked(kinahCredit);
				for (SoldEntry entry : entries) {
					if (entry.wholeStack()) {
						if (entry.keepForRepurchase())
							putLocked(entry.item());
						else {
							entry.item().setPersistentState(entry.oldState());
							itemStorage.putItem(entry.item());
						}
					} else {
						entry.item().setItemCount(entry.oldCount());
						if (entry.sold() != null)
							IDFactory.getInstance().releaseId(entry.sold().getObjectId());
					}
				}
				return null;
			}
			for (SoldEntry entry : entries) {
				if (entry.sold() != null)
					entry.sold().setRepurchasePrice(entry.reward());
				if (entry.wholeStack()) {
					ExpireTimerTask.getInstance().unregisterExpirable(entry.item(), seller);
					if (!entry.keepForRepurchase() && entry.oldState() == PersistentState.NEW)
						IDFactory.getInstance().releaseId(entry.item().getObjectId());
				}
			}
		}
		for (SoldEntry entry : entries) {
			if (entry.wholeStack()) {
				if (entry.keepForRepurchase())
					onMovedOut(entry.item(), seller, ItemDeleteType.SELL);
				else
					onDeleted(entry.item(), ItemDeleteType.SELL, seller);
			} else
				ItemPacketService.sendItemPacket(seller, storageType, entry.item(), ItemUpdateType.DEC_ITEM_USE);
		}
		notifyKinahChange(seller, kinahCredit, ItemUpdateType.INC_KINAH_SELL);
		return repurchaseItems;
	}

	/**
	 * Takes payment and moves the item back to the cube under the caller's item save lock.
	 */
	public boolean repurchase(Player buyer, Item item) {
		long price = item.getRepurchasePrice();
		long oldCount = item.getItemCount();
		Map<Item, Long> changedStacks = new LinkedHashMap<>();
		long oldBalance;
		boolean merged;
		synchronized (this) {
			oldBalance = getKinah();
			if (price < 0 || oldBalance < price || item.getItemLocation() != StorageType.REPURCHASE.getId()
				|| getItemByObjId(item.getObjectId()) != null || !canStore(item, oldCount))
				return false;

			long remaining = item.getItemTemplate().isStackable() ? mergeStoreStackLocked(item, oldCount, changedStacks) : oldCount;
			merged = remaining == 0;
			long oldSlot = item.getEquipmentSlot();
			if (merged)
				item.setPersistentState(PersistentState.DELETED);
			else {
				item.setItemCount(remaining);
				item.setItemLocation(storageType.getId());
				item.setEquipmentSlot(ItemStorage.FIRST_AVAILABLE_SLOT);
			}
			List<Item> changedItems = new ArrayList<>(changedStacks.keySet());
			changedItems.add(item);
			Item payment = kinahItem;
			if (price > 0) {
				payment.setItemCount(oldBalance - price);
				changedItems.add(payment);
			}
			if (!InventoryDAO.storeAtomically(changedItems, buyer.getObjectId())) {
				restoreKinahLocked(payment, oldBalance);
				changedStacks.forEach(Item::setItemCount);
				item.setItemCount(oldCount);
				item.setItemLocation(StorageType.REPURCHASE.getId());
				item.setEquipmentSlot(oldSlot);
				return false;
			}
			if (!merged) {
				itemStorage.putItem(item);
				ExpireTimerTask.getInstance().registerExpirable(item, buyer);
			}
		}
		notifyStoreStacks(buyer, changedStacks.keySet());
		if (!merged)
			onAdded(item, ItemAddType.ITEM_COLLECT, buyer);
		if (price > 0)
			ItemPacketService.sendItemPacket(buyer, storageType, getKinahItem(), ItemUpdateType.DEC_KINAH_BUY);
		return true;
	}

	private record TakenStack(Item item, long oldCount, PersistentState oldState, boolean removed) {}

	/**
	 * Takes the attachment, the passes a non-tradeable attachment costs and the kinah from the sender, and saves them with the letter in one
	 * transaction.
	 * 
	 * @param item
	 *          the item to attach or null
	 * @param kinah
	 *          the attached kinah plus the postage
	 * @param letter
	 *          the new letter, which gets the attachment
	 * @return False if the sender no longer had what was checked or the database write failed.
	 */
	public boolean sendMail(Player sender, Item item, long count, int passItemId, long passCount, long kinah, Letter letter) {
		List<TakenStack> passes = new ArrayList<>();
		Item attachment = null;
		boolean wholeStack = false;
		synchronized (sender.getItemSaveLock()) {
			synchronized (this) {
				long balance = getKinah();
				if (kinah < 0 || balance < kinah || passCount > 0 && getItemCountByItemId(passItemId) < passCount)
					return false;
				if (item != null && (count <= 0 || getItemByObjId(item.getObjectId()) != item || item.isEquipped() || count > item.getItemCount()
					|| passCount > 0 && item.getItemId() == passItemId))
					return false;
				List<Item> changedItems = new ArrayList<>();
				long passesLeft = passCount;
				for (Item pass : passCount > 0 ? itemStorage.getItemsById(passItemId) : List.<Item> of()) {
					if (passesLeft == 0)
						break;
					long oldCount = pass.getItemCount();
					long taken = Math.min(oldCount, passesLeft);
					passesLeft -= taken;
					TakenStack stack = new TakenStack(pass, oldCount, pass.getPersistentState(), taken == oldCount);
					if (stack.removed()) {
						remove(pass);
						pass.setPersistentState(PersistentState.DELETED);
					} else
						pass.setItemCount(oldCount - taken);
					passes.add(stack);
					changedItems.add(pass);
				}
				Item payment = kinahItem;
				if (kinah > 0) {
					payment.setItemCount(balance - kinah);
					changedItems.add(payment);
				}
				long oldCount = item == null ? 0 : item.getItemCount();
				int oldPackCount = item == null ? 0 : item.getPackCount();
				if (item != null) {
					wholeStack = count == oldCount;
					if (wholeStack) {
						remove(item);
						attachment = item;
					} else {
						item.setItemCount(oldCount - count);
						changedItems.add(item);
						attachment = ItemFactory.newItem(item.getItemId(), count);
						attachment.setExpireTime(item.getExpireTime());
					}
					if (attachment.getPackCount() > 0)
						attachment.setPackCount(-attachment.getPackCount());
					attachment.setItemLocation(StorageType.MAILBOX.getId());
					changedItems.add(attachment);
				}
				letter.setAttachedItem(attachment);
				if (!InventoryDAO.storeWithLetter(changedItems, sender.getObjectId(), letter, PersistentState.NEW)) {
					restoreKinahLocked(payment, balance);
					for (TakenStack pass : passes) {
						if (pass.removed()) {
							pass.item().setPersistentState(pass.oldState());
							itemStorage.putItem(pass.item());
						} else
							pass.item().setItemCount(pass.oldCount());
					}
					if (wholeStack) {
						item.setPackCount(oldPackCount);
						putLocked(item);
					} else if (item != null) {
						item.setItemCount(oldCount);
						IDFactory.getInstance().releaseId(attachment.getObjectId());
					}
					return false;
				}
				for (TakenStack pass : passes) {
					if (pass.removed()) {
						ExpireTimerTask.getInstance().unregisterExpirable(pass.item(), sender);
						if (pass.oldState() == PersistentState.NEW)
							IDFactory.getInstance().releaseId(pass.item().getObjectId());
					}
				}
				if (wholeStack)
					ExpireTimerTask.getInstance().unregisterExpirable(item, sender);
			}
			if (attachment != null)
				ItemStoneListDAO.save(List.of(attachment));
		}
		if (kinah > 0)
			ItemPacketService.sendItemPacket(sender, storageType, getKinahItem(), ItemUpdateType.DEC_KINAH_BUY);
		for (TakenStack pass : passes) {
			if (pass.removed())
				onDeleted(pass.item(), ItemDeleteType.USE, sender);
			else
				ItemPacketService.sendItemPacket(sender, storageType, pass.item(), ItemUpdateType.DEC_ITEM_USE);
		}
		if (wholeStack)
			onMovedOut(item, sender, ItemDeleteType.DEFAULT);
		else if (item != null)
			ItemPacketService.sendItemPacket(sender, storageType, item, ItemUpdateType.DEC_ITEM_USE);
		return true;
	}

	/**
	 * Moves the letter's item or kinah into this storage and saves both with the letter in one transaction. An expired item is deleted instead.
	 * 
	 * @return False if the letter has no such attachment, there is no room or the database write failed.
	 */
	public boolean takeMailAttachment(Player recipient, Letter letter, boolean kinah) {
		Item item;
		boolean expired = false;
		KinahCredit kinahCredit = null;
		synchronized (recipient.getItemSaveLock()) {
			synchronized (this) {
				if (kinah) {
					item = null;
					long amount = letter.getAttachedKinah();
					if (amount <= 0)
						return false;
					kinahCredit = creditKinahLocked(amount);
					if (getKinah() - kinahCredit.previousBalance() != amount) { // the rest would be lost above the maximum balance
						restoreKinahLocked(kinahCredit);
						return false;
					}
					letter.setAttachedKinah(0);
					if (!InventoryDAO.storeWithLetter(List.of(kinahItem), recipient.getObjectId(), letter, PersistentState.UPDATE_REQUIRED)) {
						restoreKinahLocked(kinahCredit);
						letter.setAttachedKinah(amount);
						return false;
					}
				} else {
					item = letter.getAttachedItem();
					if (item == null)
						return false;
					expired = item.getExpireTime() != 0 && item.getExpireTime() <= System.currentTimeMillis() / 1000;
					PersistentState oldState = item.getPersistentState();
					if (expired)
						item.setPersistentState(PersistentState.DELETED);
					else if (getFreeSlots(item.getItemTemplate().getExtraInventoryId()) <= 0 || !putLocked(item))
						return false;
					letter.setAttachedItem(null);
					if (!InventoryDAO.storeWithLetter(List.of(item), recipient.getObjectId(), letter, PersistentState.UPDATE_REQUIRED)) {
						if (!expired)
							remove(item);
						item.setItemLocation(StorageType.MAILBOX.getId());
						item.setPersistentState(oldState);
						letter.setAttachedItem(item);
						return false;
					}
					if (!expired)
						ExpireTimerTask.getInstance().registerExpirable(item, recipient);
				}
			}
		}
		if (kinahCredit != null)
			notifyKinahChange(recipient, kinahCredit, ItemUpdateType.INC_KINAH_COLLECT);
		else if (!expired)
			onAdded(item, ItemAddType.MAIL, recipient);
		return true;
	}

	public static boolean sellPrivateStoreItem(Player seller, Player buyer, Item item, long count, long price) {
		Player first = seller.getObjectId() < buyer.getObjectId() ? seller : buyer;
		Player second = first == seller ? buyer : seller;
		Storage source = seller.getInventory();
		Storage destination = buyer.getInventory();
		PrivateSale sale;
		synchronized (first.getItemSaveLock()) {
			synchronized (second.getItemSaveLock()) {
				synchronized (first.getInventory()) {
					synchronized (second.getInventory()) {
						sale = source.storePrivateSale(seller, buyer, item, count, price);
					}
				}
				if (sale != null && sale.delivered() == item)
					ItemStoneListDAO.save(List.of(item));
			}
		}
		if (sale == null)
			return false;
		if (sale.deleted())
			source.onDeleted(item, ItemDeleteType.USE, seller);
		else if (sale.removed())
			source.onMovedOut(item, seller, ItemDeleteType.USE);
		else
			ItemPacketService.sendItemPacket(seller, source.storageType, item, ItemUpdateType.DEC_ITEM_USE);
		destination.notifyStoreStacks(buyer, sale.updatedStacks());
		if (sale.delivered() != null)
			destination.onAdded(sale.delivered(), ItemAddType.ITEM_COLLECT, buyer);
		source.notifyKinahChange(seller, sale.kinahCredit(), ItemUpdateType.INC_KINAH_COLLECT);
		if (price > 0)
			ItemPacketService.sendItemPacket(buyer, destination.storageType, destination.getKinahItem(), ItemUpdateType.DEC_KINAH_BUY);
		return true;
	}

	/**
	 * @param removed
	 *          The source item left the seller's cube.
	 * @param deleted
	 *          Its database row was deleted too: the buyer got the count on his own stacks instead of the item itself.
	 */
	private record PrivateSale(Item delivered, List<Item> updatedStacks, boolean removed, boolean deleted, KinahCredit kinahCredit) {}

	private record KinahCredit(Item item, long previousBalance, boolean created, boolean changed) {
		boolean touched() {
			return created || changed;
		}
	}

	private PrivateSale storePrivateSale(Player seller, Player buyer, Item item, long count, long price) {
		Storage destination = buyer.getInventory();
		long buyerBalance = destination.getKinah();
		long oldCount = item.getItemCount();
		if (count <= 0 || price < 0 || buyerBalance < price || !destination.canStore(item, count)
			|| destination.getItemByObjId(item.getObjectId()) != null || getItemByObjId(item.getObjectId()) != item || count > oldCount)
			return null;

		boolean stackSale = item.getItemTemplate().isStackable();
		boolean removed = oldCount == count;
		Map<Item, Long> changedStacks = new LinkedHashMap<>();
		Item delivered = item;
		PersistentState oldState = item.getPersistentState();
		long oldSlot = item.getEquipmentSlot();
		int oldPackCount = item.getPackCount();
		if (!stackSale && !removed)
			return null;
		List<Item> sellerItems = new ArrayList<>(2);
		if (removed)
			remove(item);
		if (stackSale) {
			long remaining = destination.mergeStoreStackLocked(item, count, changedStacks);
			delivered = remaining == 0 ? null : ItemFactory.newItem(item.getItemId(), remaining);
			if (delivered != null)
				delivered.setExpireTime(item.getExpireTime());
			if (removed)
				item.setPersistentState(PersistentState.DELETED);
			else
				item.setItemCount(oldCount - count);
			sellerItems.add(item);
		} else if (oldPackCount > 0)
			item.setPackCount(oldPackCount - 1);
		List<Item> buyerItems = new ArrayList<>(changedStacks.keySet());
		if (delivered != null) {
			delivered.setItemLocation(destination.storageType.getId());
			delivered.setEquipmentSlot(ItemStorage.FIRST_AVAILABLE_SLOT);
			buyerItems.add(delivered);
		}
		KinahCredit kinahCredit = creditKinahLocked(price);
		if (kinahCredit.touched())
			sellerItems.add(kinahCredit.item());
		Item payment = destination.kinahItem;
		if (price > 0) {
			payment.setItemCount(buyerBalance - price);
			buyerItems.add(payment);
		}
		if (!InventoryDAO.storePrivateStoreSale(buyerItems, buyer.getObjectId(), sellerItems, seller.getObjectId())) {
			restoreKinahLocked(kinahCredit);
			destination.restoreKinahLocked(payment, buyerBalance);
			if (stackSale) {
				if (removed) {
					item.setPersistentState(oldState);
					itemStorage.putItem(item);
				} else
					item.setItemCount(oldCount);
				changedStacks.forEach(Item::setItemCount);
				if (delivered != null)
					IDFactory.getInstance().releaseId(delivered.getObjectId());
			} else {
				item.setPackCount(oldPackCount);
				item.setEquipmentSlot(oldSlot);
				putLocked(item);
			}
			return null;
		}
		if (stackSale && removed) {
			ExpireTimerTask.getInstance().unregisterExpirable(item, seller);
			if (oldState == PersistentState.NEW)
				IDFactory.getInstance().releaseId(item.getObjectId());
		}
		if (delivered != null) {
			destination.itemStorage.putItem(delivered);
			ExpireTimerTask.getInstance().registerExpirable(delivered, buyer);
		}
		return new PrivateSale(delivered, List.copyOf(changedStacks.keySet()), removed, stackSale && removed, kinahCredit);
	}

	private long mergeStoreStackLocked(Item item, long count, Map<Item, Long> changedStacks) {
		// Keep the purchase in the cube so combat cannot spend tentative charges from an equipped stack during the transaction.
		for (Item target : itemStorage.getItemsById(item.getItemId())) {
			long previous = target.getItemCount();
			count = target.increaseItemCount(count);
			if (target.getItemCount() != previous)
				changedStacks.put(target, previous);
			if (count == 0)
				break;
		}
		return count;
	}

	private void notifyStoreStacks(Player buyer, Iterable<Item> stacks) {
		for (Item stack : stacks)
			ItemPacketService.sendItemPacket(buyer, storageType, stack, ItemUpdateType.INC_ITEM_COLLECT);
	}

	private KinahCredit creditKinahLocked(long amount) {
		if (amount <= 0)
			return new KinahCredit(kinahItem, getKinah(), false, false);
		boolean created = kinahItem == null;
		if (created)
			putLocked(ItemFactory.newItem(ItemId.KINAH, 0));
		long balance = kinahItem.getItemCount();
		long available = Math.max(0, kinahItem.getItemTemplate().getMaxStackCount() - balance);
		if (available > 0)
			kinahItem.setItemCount(balance + Math.min(amount, available));
		return new KinahCredit(kinahItem, balance, created, available > 0);
	}

	private void restoreKinahLocked(KinahCredit credit) {
		restoreKinahLocked(credit.created() ? null : credit.item(), credit.previousBalance());
	}

	private void restoreKinahLocked(Item previousKinah, long previousBalance) {
		if (previousKinah == null && kinahItem != null) {
			IDFactory.getInstance().releaseId(kinahItem.getObjectId());
			kinahItem = null;
		} else if (previousKinah != null && previousKinah.getItemCount() != previousBalance)
			previousKinah.setItemCount(previousBalance);
	}

	private void notifyKinahChange(Player player, KinahCredit credit, ItemUpdateType updateType) {
		if (credit.item() == null)
			return;
		if (credit.created())
			onAdded(credit.item(), ItemAddType.ITEM_COLLECT, player);
		if (credit.changed())
			ItemPacketService.sendItemPacket(player, storageType, credit.item(), updateType);
	}

	boolean decreaseByItemId(int itemId, long count, Player actor) {
		return decreaseByItemId(itemId, count, null, actor);
	}

	boolean decreaseByItemId(int itemId, long count, QuestStatus questStatus, Player actor) {
		ItemDeleteType deleteType = questStatus != null ? ItemDeleteType.fromQuestStatus(questStatus) : ItemDeleteType.USE;
		List<Item> changedItems = new ArrayList<>();
		List<Item> removedItems = new ArrayList<>();
		synchronized (this) { // all stacks at once, so another thread can't take from them in between
			if (itemStorage.getItemsById(itemId).isEmpty())
				return false;
			count = decreaseByItemIdLocked(itemId, count, changedItems, removedItems);
		}
		changedItems.forEach(item -> ItemPacketService.sendItemPacket(actor, storageType, item, ItemUpdateType.DEC_ITEM_USE));
		removedItems.forEach(item -> onDeleted(item, deleteType, actor));
		return count == 0;
	}

	/**
	 * @param counts
	 *          item ID -> count to take
	 * @return False if there is not enough of any item, nothing is taken in this case
	 */
	public boolean decreaseByItemIds(Player actor, Map<Integer, Integer> counts) {
		List<Item> changedItems = new ArrayList<>();
		List<Item> removedItems = new ArrayList<>();
		synchronized (this) {
			if (counts.entrySet().stream().anyMatch(entry -> getItemCountByItemId(entry.getKey()) < entry.getValue()))
				return false;
			counts.forEach((itemId, count) -> decreaseByItemIdLocked(itemId, count, changedItems, removedItems));
		}
		changedItems.forEach(item -> ItemPacketService.sendItemPacket(actor, storageType, item, ItemUpdateType.DEC_ITEM_USE));
		removedItems.forEach(item -> onDeleted(item, ItemDeleteType.USE, actor));
		return true;
	}

	private long decreaseByItemIdLocked(int itemId, long count, List<Item> changedItems, List<Item> removedItems) {
		for (Item item : itemStorage.getItemsById(itemId)) {
			if (count == 0)
				break;
			count = decreaseItemCountLocked(item, count);
			if (item.getItemCount() > 0 || item.getItemTemplate().isKinah())
				changedItems.add(item);
			else if (deleteLocked(item))
				removedItems.add(item);
		}
		return count;
	}

	boolean decreaseByObjectId(int itemObjId, long count, Player actor) {
		return decreaseByObjectId(itemObjId, count, ItemUpdateType.DEC_ITEM_USE, actor);
	}

	boolean decreaseByObjectId(int itemObjId, long count, QuestStatus questStatus, Player actor) {
		return decreaseByObjectId(itemObjId, count, ItemUpdateType.DEC_ITEM_USE, questStatus, actor);
	}

	boolean decreaseByObjectId(int itemObjId, long count, ItemUpdateType updateType, Player actor) {
		return decreaseByObjectId(itemObjId, count, updateType, null, actor);
	}

	private boolean decreaseByObjectId(int itemObjId, long count, ItemUpdateType updateType, QuestStatus questStatus, Player actor) {
		ItemDeleteType deleteType = questStatus != null ? ItemDeleteType.fromQuestStatus(questStatus) : ItemDeleteType.fromUpdateType(updateType);
		Item item;
		boolean used, deleted = false;
		synchronized (this) { // the check and the decrease at once, or two threads could both take the last of the stack
			item = itemStorage.getItemByObjId(itemObjId);
			if (item == null || item.getItemCount() < count)
				return false;
			decreaseItemCountLocked(item, count);
			used = item.getItemCount() <= 0 && !item.getItemTemplate().isKinah();
			if (used)
				deleted = deleteLocked(item);
		}
		if (deleted)
			onDeleted(item, deleteType, actor);
		else if (!used)
			ItemPacketService.sendItemPacket(actor, storageType, item, updateType);
		return true;
	}

	@Override
	public Item getFirstItemByItemId(int itemId) {
		return this.itemStorage.getFirstItemById(itemId);
	}

	@Override
	public List<Item> getItemsWithKinah() {
		List<Item> items = this.itemStorage.getItems();
		if (this.kinahItem != null) {
			items.add(this.kinahItem);
		}
		return items;
	}

	@Override
	public List<Item> getItems() {
		return this.itemStorage.getItems();
	}

	@Override
	public List<Item> getItemsByItemId(int itemId) {
		return this.itemStorage.getItemsById(itemId);
	}

	@Override
	public Queue<Item> getDeletedItems() {
		return deletedItems;
	}

	@Override
	public Item getItemByObjId(int itemObjId) {
		return this.itemStorage.getItemByObjId(itemObjId);
	}

	@Override
	public long getItemCountByItemId(int itemId) {
		List<Item> temp = this.itemStorage.getItemsById(itemId);
		if (temp.size() == 0)
			return 0;

		long cnt = 0;
		for (Item item : temp)
			cnt += item.getItemCount();

		return cnt;
	}

	@Override
	public boolean isFull() {
		return this.itemStorage.isFull();
	}

	public boolean isFullSpecialCube() {
		return this.itemStorage.isFullSpecialCube();
	}

	public boolean isFull(int inventory) {
		if (inventory > 0) {
			return isFullSpecialCube();
		}
		return isFull();
	}

	public synchronized boolean canStore(Item item, long count) {
		ItemTemplate template = item.getItemTemplate();
		long freeSlots = getFreeSlots(template.getExtraInventoryId());
		if (!template.isStackable())
			return freeSlots > 0;
		long maxStack = template.getMaxStackCount();
		if (freeSlots >= Math.ceilDiv(count, maxStack))
			return true;
		long rest = count - getStackRoom(template.getTemplateId());
		return rest <= 0 || freeSlots >= Math.ceilDiv(rest, maxStack);
	}

	/**
	 * Purchases top up the incomplete stacks of the same item first (see {@link #mergeStoreStackLocked}), so a full cube can still take them.
	 * 
	 * @return True if the free slots of each cube suffice for what the stacks cannot take.
	 */
	public synchronized boolean canStore(Map<Item, Long> counts) {
		if (counts.size() == 1) {
			Map.Entry<Item, Long> entry = counts.entrySet().iterator().next();
			return canStore(entry.getKey(), entry.getValue());
		}
		Map<Integer, Long> stackRoom = new HashMap<>();
		long freeCubeSlots = getFreeSlots();
		long freeSpecialCubeSlots = getSpecialCubeFreeSlots();
		for (Map.Entry<Item, Long> entry : counts.entrySet()) {
			ItemTemplate template = entry.getKey().getItemTemplate();
			long count = entry.getValue();
			long neededSlots = 1;
			if (template.isStackable()) {
				long room = stackRoom.computeIfAbsent(template.getTemplateId(), this::getStackRoom);
				if (count <= room) {
					stackRoom.put(template.getTemplateId(), room - count);
					continue;
				}
				long rest = count - room;
				long maxStack = template.getMaxStackCount();
				neededSlots = Math.ceilDiv(rest, maxStack);
				// the new stack takes later purchases of the same item
				stackRoom.put(template.getTemplateId(), (maxStack - rest % maxStack) % maxStack);
			}
			if (template.getExtraInventoryId() > 0) {
				if ((freeSpecialCubeSlots -= neededSlots) < 0)
					return false;
			} else if ((freeCubeSlots -= neededSlots) < 0)
				return false;
		}
		return true;
	}

	private long getStackRoom(int itemId) {
		long room = 0;
		for (Item stack : itemStorage.getItemsById(itemId))
			room += Math.max(0, stack.getItemTemplate().getMaxStackCount() - stack.getItemCount());
		return room;
	}

	public int getFreeSlots(int inventory) {
		if (inventory > 0) {
			return getSpecialCubeFreeSlots();
		}
		return getFreeSlots();
	}

	public int getSpecialCubeFreeSlots() {
		return this.itemStorage.getSpecialCubeFreeSlots();
	}

	@Override
	public int getFreeSlots() {
		return this.itemStorage.getFreeSlots();
	}

	public void setLimit(int limit) {
		itemStorage.setLimit(limit);
	}

	@Override
	public int getLimit() {
		return this.itemStorage.getLimit();
	}

	@Override
	public int getRowLength() {
		return this.itemStorage.getRowLength();
	}

	@Override
	public final PersistentState getPersistentState() {
		return persistentState;
	}

	@Override
	public final void setPersistentState(PersistentState persistentState) {
		this.persistentState = persistentState;
	}

	@Override
	public int size() {
		return itemStorage.size();
	}
}
