package com.aionemu.gameserver.network.aion.serverpackets;

import java.util.Collections;
import java.util.List;

import com.aionemu.gameserver.model.gameobjects.Item;
import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.AionServerPacket;
import com.aionemu.gameserver.network.aion.iteminfo.ItemInfoBlob;
import com.aionemu.gameserver.services.item.ItemPacketService.ItemAddType;

/**
 * @author kosyachok, -Nemesiss-
 */
public class SM_WAREHOUSE_ADD_ITEM extends AionServerPacket {

	private final int warehouseType;
	private final List<Item> items;
	private final ItemAddType addType;

	public SM_WAREHOUSE_ADD_ITEM(Item item, int warehouseType, ItemAddType addType) {
		this.warehouseType = warehouseType;
		this.items = Collections.singletonList(item);
		this.addType = addType;
	}

	@Override
	protected void writeImpl(AionConnection con) {
		writeC(warehouseType);
		writeH(addType.getMask());
		writeH(items.size());
		for (Item item : items)
			writeItemInfo(item);
	}

	private void writeItemInfo(Item item) {
		writeD(item.getObjectId());
		writeD(item.getItemId());
		writeC(0); // some item info (4 - weapon, 7 - armor, 8 - rings, 17 - bottles)
		writeS(item.getL10n());
		ItemInfoBlob.getFullBlob(item).writeMe(getBuf());
		writeH((int) (item.getEquipmentSlot() & 0xFFFF));
	}
}
