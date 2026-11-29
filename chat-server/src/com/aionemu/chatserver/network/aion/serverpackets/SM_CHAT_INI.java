package com.aionemu.chatserver.network.aion.serverpackets;

import com.aionemu.chatserver.network.aion.AionConnection;
import com.aionemu.chatserver.network.aion.AionServerPacket;

/**
 * @author ginho1
 */
public class SM_CHAT_INI extends AionServerPacket {

	private final int msgIndex;

	public SM_CHAT_INI(int msgIndex) {
		this.msgIndex = msgIndex;
	}

	@Override
	protected void writeImpl(AionConnection connection) {
		writeD(msgIndex);
		writeH(0); // result: 0 = ok, 3 = unsupported version
	}
}
