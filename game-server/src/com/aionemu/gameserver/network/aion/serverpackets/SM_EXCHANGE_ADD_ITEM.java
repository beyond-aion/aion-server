package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.model.gameobjects.Item;
import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.AionServerPacket;
import com.aionemu.gameserver.network.aion.iteminfo.ItemInfoBlob;

/**
 * @author Avol, ATracer
 */
public class SM_EXCHANGE_ADD_ITEM extends AionServerPacket {

	private final int action;
	private final Item item;

	public SM_EXCHANGE_ADD_ITEM(int action, Item item) {
		this.action = action;
		this.item = item;
	}

	@Override
	protected void writeImpl(AionConnection con) {
		writeC(action); // 0 -self 1-other
		writeD(item.getItemId());
		writeD(item.getObjectId());
		writeS(item.getL10n());
		ItemInfoBlob.getFullBlob(item).writeMe(getBuf());
	}
}
