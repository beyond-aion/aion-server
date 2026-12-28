package com.aionemu.gameserver.network.aion.serverpackets;

import java.util.List;
import java.util.Map;

import com.aionemu.gameserver.model.town.Town;
import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * @author ViAl
 */
public class SM_TOWNS_LIST extends SharedServerPacket {

	private final List<Town.Snapshot> towns;

	public SM_TOWNS_LIST(Map<Integer, Town> towns) {
		this.towns = towns.values().stream().map(Town::snapshot).toList();
	}

	@Override
	protected void writeImpl() {
		writeH(towns.size());
		for (Town.Snapshot town : towns) {
			writeD(town.id());
			writeD(town.level());
			writeD(town.levelUpEpochSeconds());
		}
	}
}
