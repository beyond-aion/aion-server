package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * @author xTz
 */
public class SM_INSTANCE_STAGE_INFO extends SharedServerPacket {

	private int type;
	private int event;
	private int unk;

	public SM_INSTANCE_STAGE_INFO(int type, int event, int unk) {
		this.type = type;
		this.event = event;
		this.unk = unk;
	}

	@Override
	protected void writeImpl() {
		writeC(type);
		writeD(0);
		writeH(event);
		writeH(unk);
	}
}
