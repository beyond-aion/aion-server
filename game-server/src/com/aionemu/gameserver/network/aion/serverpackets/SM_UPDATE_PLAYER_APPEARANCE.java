package com.aionemu.gameserver.network.aion.serverpackets;

import java.util.List;

import com.aionemu.gameserver.model.gameobjects.Item;
import com.aionemu.gameserver.network.aion.SharedServerPacket;
import com.aionemu.gameserver.network.aion.iteminfo.EquippedItemsWriter;

/**
 * @author Avol, ATracer, Neon
 */
public class SM_UPDATE_PLAYER_APPEARANCE extends SharedServerPacket {

	private final int playerId;
	private final EquippedItemsWriter equippedItems;

	public SM_UPDATE_PLAYER_APPEARANCE(int playerId, List<Item> items) {
		this.playerId = playerId;
		this.equippedItems = new EquippedItemsWriter(items);
	}

	@Override
	protected void writeImpl() {
		writeD(playerId);
		equippedItems.writeMe(buf);
	}
}
