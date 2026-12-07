package com.aionemu.chatserver.network.aion.serverpackets;

import com.aionemu.chatserver.network.aion.AionConnection;
import com.aionemu.chatserver.network.aion.AionServerPacket;

/**
 * @author ATracer
 */
public class SM_PLAYER_AUTH_RESPONSE extends AionServerPacket {

	private final int msgIndex;

	public SM_PLAYER_AUTH_RESPONSE(int msgIndex) {
		this.msgIndex = msgIndex;
	}

	@Override
	protected void writeImpl(AionConnection connection) {
		writeD(msgIndex);
		writeH(0); // result
		writeH(0x0822); // start value of the client's packet sequence numbers
	}
}
