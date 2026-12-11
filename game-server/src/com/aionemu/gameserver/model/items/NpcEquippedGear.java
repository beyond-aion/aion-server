package com.aionemu.gameserver.model.items;

import java.util.Map;
import java.util.TreeMap;

import jakarta.xml.bind.annotation.adapters.XmlJavaTypeAdapter;

import com.aionemu.gameserver.dataholders.loadingutils.adapters.NpcEquipmentList;
import com.aionemu.gameserver.dataholders.loadingutils.adapters.NpcEquippedGearAdapter;
import com.aionemu.gameserver.model.templates.item.ItemTemplate;

/**
 * @author Luno
 */
@XmlJavaTypeAdapter(NpcEquippedGearAdapter.class)
public class NpcEquippedGear {

	private volatile ItemTemplate[] items;
	private int mask;

	private NpcEquipmentList v;

	public NpcEquippedGear(NpcEquipmentList v) {
		this.v = v;
	}

	public int getItemsMask() {
		getItems();
		return mask;
	}

	/**
	 * @return Equipped items in ascending {@link ItemSlot} order.
	 */
	public ItemTemplate[] getItems() {
		ItemTemplate[] loaded = items;
		return loaded != null ? loaded : init();
	}

	@SuppressWarnings("lossy-conversions")
	private ItemTemplate[] init() {
		synchronized (this) {
			if (items == null) {
				Map<ItemSlot, ItemTemplate> loaded = new TreeMap<>();
				int loadedMask = 0;
				for (ItemTemplate item : v.items) {
					for (ItemSlot itemSlot : ItemSlot.getSlotsFor(item.getItemSlot())) {
						if (loaded.putIfAbsent(itemSlot, item) == null) {
							loadedMask |= itemSlot.getSlotIdMask();
							break;
						}
					}
				}
				mask = loadedMask;
				items = loaded.values().toArray(ItemTemplate[]::new); // written last, so a reader on another thread never sees uninitialized state
				v = null;
			}
			return items;
		}
	}

	public ItemTemplate getItem(ItemSlot itemSlot) {
		if (itemSlot.isCombo())
			return null;
		ItemTemplate[] loaded = getItems();
		int bit = (int) itemSlot.getSlotIdMask();
		return (mask & bit) == 0 ? null : loaded[Integer.bitCount(mask & (bit - 1))];
	}

}
