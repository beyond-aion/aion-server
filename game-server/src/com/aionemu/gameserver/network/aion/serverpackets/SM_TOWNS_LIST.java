package com.aionemu.gameserver.network.aion.serverpackets;

import java.util.Map;

import com.aionemu.gameserver.model.town.Town;
import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * @author ViAl
 */
public class SM_TOWNS_LIST extends SharedServerPacket {

	private Map<Integer, Town> towns;

	public SM_TOWNS_LIST(Map<Integer, Town> towns) {
		this.towns = towns;
	}

	@Override
	protected void writeImpl() {
		writeH(towns.size());
		for (Town town : towns.values()) {
			writeD(town.getId());
			writeD(town.getLevel());
			writeD((int) (town.getLevelUpDate().getTime() / 1000));
		}
	}
}
