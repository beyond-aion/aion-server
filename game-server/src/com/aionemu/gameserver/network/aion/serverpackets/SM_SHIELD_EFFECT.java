package com.aionemu.gameserver.network.aion.serverpackets;

import java.util.Collection;
import java.util.List;

import com.aionemu.gameserver.model.siege.SiegeLocation;
import com.aionemu.gameserver.network.aion.SharedServerPacket;
import com.aionemu.gameserver.services.SiegeService;

/**
 * @author xTz, Source
 */
public class SM_SHIELD_EFFECT extends SharedServerPacket {

	private record Shield(int locationId, int active) {

		Shield(SiegeLocation location) {
			this(location.getLocationId(), location.isUnderShield() ? 1 : 0);
		}
	}

	private final List<Shield> locations;

	public SM_SHIELD_EFFECT(Collection<SiegeLocation> locations) {
		this.locations = locations.stream().map(Shield::new).toList();
	}

	public SM_SHIELD_EFFECT(int locationId) {
		locations = List.of(new Shield(SiegeService.getInstance().getSiegeLocation(locationId)));
	}

	@Override
	protected void writeImpl() {
		writeH(locations.size());
		for (Shield location : locations) {
			writeD(location.locationId());
			writeC(location.active());
		}
	}
}
