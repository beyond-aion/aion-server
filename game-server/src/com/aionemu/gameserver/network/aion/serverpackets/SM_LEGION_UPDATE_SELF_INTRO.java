package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * @author Simple
 */
public class SM_LEGION_UPDATE_SELF_INTRO extends SharedServerPacket {

	private String selfintro;
	private int playerObjId;

	public SM_LEGION_UPDATE_SELF_INTRO(int playerObjId, String selfintro) {
		this.selfintro = selfintro;
		this.playerObjId = playerObjId;
	}

	@Override
	protected void writeImpl() {
		writeD(playerObjId);
		writeS(selfintro);
	}
}
