package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.model.ClientBroadcastType;
import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * @author xTz
 */
public class SM_GROUP_DATA_EXCHANGE extends SharedServerPacket {

	private final ClientBroadcastType broadcastType;
	private final byte teamTag;
	private final byte[] payload;

	// Forward unknown team tags unchanged.
	public SM_GROUP_DATA_EXCHANGE(byte teamTag, byte[] payload) {
		this.broadcastType = ClientBroadcastType.TEAM;
		this.teamTag = teamTag;
		this.payload = payload.clone();
	}

	// All house broadcasts use HOUSE on the receiving client.
	public SM_GROUP_DATA_EXCHANGE(byte[] payload) {
		this.broadcastType = ClientBroadcastType.HOUSE;
		this.teamTag = 0;
		this.payload = payload.clone();
	}

	@Override
	protected void writeImpl() {
		writeC(broadcastType.getId());
		if (broadcastType == ClientBroadcastType.TEAM)
			writeC(teamTag);
		writeD(payload.length);
		writeB(payload);
	}
}
