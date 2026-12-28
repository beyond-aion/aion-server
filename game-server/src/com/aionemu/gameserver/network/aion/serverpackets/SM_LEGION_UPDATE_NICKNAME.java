package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * @author Simple
 */
public class SM_LEGION_UPDATE_NICKNAME extends SharedServerPacket {

	private int playerObjId;
	private String newNickname;

	public SM_LEGION_UPDATE_NICKNAME(int playerObjId, String newNickname) {
		this.playerObjId = playerObjId;
		this.newNickname = newNickname;
	}

	@Override
	protected void writeImpl() {
		writeD(playerObjId);
		writeS(newNickname);
	}
}
