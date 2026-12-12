package com.aionemu.gameserver.model.trade;

import com.aionemu.gameserver.model.gameobjects.Item;

/**
 * @author ATracer
 */
public class ExchangeItem {

	private int itemObjId;
	private long itemCount;
	private Item item;

	/**
	 * Used when exchange item != original item
	 */
	public ExchangeItem(int itemObjId, long itemCount, Item item) {
		this.itemObjId = itemObjId;
		this.itemCount = itemCount;
		this.item = item;
	}

	public void setItem(Item item) {
		this.item = item;
	}

	public void addCount(long countToAdd) {
		this.itemCount += countToAdd;
		this.item.setItemCount(itemCount);
	}

	public Item getItem() {
		return item;
	}

	public int getItemObjId() {
		return itemObjId;
	}

	public long getItemCount() {
		return itemCount;
	}
}
