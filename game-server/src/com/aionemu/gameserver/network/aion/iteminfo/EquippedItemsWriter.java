package com.aionemu.gameserver.network.aion.iteminfo;

import java.util.List;

import com.aionemu.gameserver.model.gameobjects.Item;
import com.aionemu.gameserver.model.items.ItemSlot;
import com.aionemu.gameserver.network.PacketWriteHelper;

import io.netty.buffer.ByteBuf;

public final class EquippedItemsWriter extends PacketWriteHelper {

	private final List<Item> items;

	public EquippedItemsWriter(List<Item> items) {
		this.items = items;
	}

	@Override
	public void writeMe(ByteBuf buf) {
		long mask = 0;
		for (Item item : items) {
			long slot = item.getEquipmentSlot();
			mask |= slot;
			// Two-handed weapons occupy both slots but the client renders them only in the main hand.
			if (ItemSlot.isTwoHandedWeapon(slot))
				mask &= ~ItemSlot.SUB_HAND.getSlotIdMask();
		}

		writeD(buf, (int) mask);
		for (Item item : items) {
			writeD(buf, item.getItemSkinTemplate().getTemplateId());
			writeD(buf, item.getGodStoneId());
			writeDyeInfo(buf, item.getItemColor());
			writeH(buf, item.getItemEnchantParam());
			writeH(buf, 0); // 4.7
		}
	}
}
