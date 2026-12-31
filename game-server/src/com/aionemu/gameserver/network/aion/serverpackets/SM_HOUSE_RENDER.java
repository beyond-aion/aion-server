package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.model.house.House;
import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.AionServerPacket;

/**
 * @author Rolandas, Neon
 */
public class SM_HOUSE_RENDER extends AionServerPacket {

	private final HouseInfoWriter houseInfo;

	public SM_HOUSE_RENDER(House house) {
		houseInfo = new HouseInfoWriter(house);
	}

	@Override
	protected void writeImpl(AionConnection con) {
		houseInfo.writeMe(buf);
	}
}
