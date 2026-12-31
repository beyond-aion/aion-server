package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * @author Mr. Poke
 */
public class SM_CRAFT_ANIMATION extends SharedServerPacket {

	private int playerObjId;
	private int targetObjectId;
	private int skillId;
	private int action;

	public SM_CRAFT_ANIMATION(int playerObjId, int targetObjectId, int skillId, int action) {
		this.playerObjId = playerObjId;
		this.targetObjectId = targetObjectId;
		this.skillId = skillId;
		this.action = action;
	}

	@Override
	protected void writeImpl() {
		writeD(playerObjId);
		writeD(targetObjectId);
		writeH(skillId);
		writeC(action);
	}
}
