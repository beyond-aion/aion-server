package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.network.aion.SharedServerPacket;

public class SM_FORTRESS_INFO extends SharedServerPacket {

	private int locationId;
	private boolean teleportStatus;

	public SM_FORTRESS_INFO(int locationId, boolean teleportStatus) {
		this.locationId = locationId;
		this.teleportStatus = teleportStatus;
	}

	@Override
	protected void writeImpl() {
		writeD(locationId);
		writeC(teleportStatus ? 1 : 0);
	}

}
