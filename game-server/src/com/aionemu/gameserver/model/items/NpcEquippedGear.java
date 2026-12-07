package com.aionemu.gameserver.model.items;

import java.util.Iterator;
import java.util.Map;
import java.util.Map.Entry;
import java.util.TreeMap;

import jakarta.xml.bind.annotation.adapters.XmlJavaTypeAdapter;

import com.aionemu.gameserver.dataholders.loadingutils.adapters.NpcEquipmentList;
import com.aionemu.gameserver.dataholders.loadingutils.adapters.NpcEquippedGearAdapter;
import com.aionemu.gameserver.model.templates.item.ItemTemplate;

/**
 * @author Luno
 */
@XmlJavaTypeAdapter(NpcEquippedGearAdapter.class)
public class NpcEquippedGear implements Iterable<Entry<ItemSlot, ItemTemplate>> {

	private volatile Map<ItemSlot, ItemTemplate> items;
	private int mask;

	private NpcEquipmentList v;

	public NpcEquippedGear(NpcEquipmentList v) {
		this.v = v;
	}

	public int getItemsMask() {
		if (items == null)
			init();
		return mask;
	}

	@Override
	public Iterator<Entry<ItemSlot, ItemTemplate>> iterator() {
		if (items == null)
			init();
		return items.entrySet().iterator();
	}

	/**
	 * Here NPC equipment mask is initialized. All NPC slot masks should be lower than 65536
	 */
	@SuppressWarnings("lossy-conversions")
	public void init() {
		synchronized (this) {
			if (items == null) {
				Map<ItemSlot, ItemTemplate> loaded = new TreeMap<>();
				int loadedMask = 0;
				for (ItemTemplate item : v.items) {
					ItemSlot[] itemSlots = ItemSlot.getSlotsFor(item.getItemSlot());
					for (ItemSlot itemSlot : itemSlots) {
						if (loaded.get(itemSlot) == null) {
							loaded.put(itemSlot, item);
							loadedMask |= itemSlot.getSlotIdMask();
							break;
						}
					}
				}
				mask = loadedMask;
				items = loaded; // written last, so a reader on another thread never sees a half filled map
			}
			v = null;
		}
	}

	public ItemTemplate getItem(ItemSlot itemSlot) {
		if (items == null)
			init();
		return items.get(itemSlot);
	}

}
