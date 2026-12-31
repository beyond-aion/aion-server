package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * @author Sweetkr
 */
public class SM_DP_INFO extends SharedServerPacket {

	private int playerObjectId;
	private int currentDp;

	public SM_DP_INFO(int playerObjectId, int currentDp) {
		this.playerObjectId = playerObjectId;
		this.currentDp = currentDp;
	}

	@Override
	protected void writeImpl() {
		writeD(playerObjectId);
		writeH(currentDp);
	}

}
