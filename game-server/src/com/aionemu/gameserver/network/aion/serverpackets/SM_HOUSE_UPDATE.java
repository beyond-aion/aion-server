package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.model.house.House;
import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * @author Rolandas, Neon
 */
public class SM_HOUSE_UPDATE extends SharedServerPacket {

	private final HouseInfoWriter houseInfo;

	public SM_HOUSE_UPDATE(House house) {
		houseInfo = new HouseInfoWriter(house);
	}

	@Override
	protected void writeImpl() {
		writeH(1); // unk
		writeH(0);
		writeH(1); // unk (if this is 0 any changed house settings are ignored on client side)

		houseInfo.writeMe(buf);
	}
}
