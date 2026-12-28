package com.aionemu.gameserver.network.aion.serverpackets;

import java.util.List;
import java.util.Map;

import com.aionemu.gameserver.model.town.Town;
import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * @author ViAl
 */
public class SM_TOWNS_LIST extends SharedServerPacket {

	private record TownInfo(int id, int level, int levelUpTime) {

		static TownInfo snapshot(Town town) {
			synchronized (town) {
				return new TownInfo(town.getId(), town.getLevel(), (int) (town.getLevelUpDate().getTime() / 1000));
			}
		}
	}

	private final List<TownInfo> towns;

	public SM_TOWNS_LIST(Map<Integer, Town> towns) {
		this.towns = towns.values().stream().map(TownInfo::snapshot).toList();
	}

	@Override
	protected void writeImpl() {
		writeH(towns.size());
		for (TownInfo town : towns) {
			writeD(town.id());
			writeD(town.level());
			writeD(town.levelUpTime());
		}
	}
}
