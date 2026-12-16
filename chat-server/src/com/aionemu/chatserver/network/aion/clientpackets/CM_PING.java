package com.aionemu.chatserver.network.aion.clientpackets;

import com.aionemu.chatserver.network.aion.AionClientPacket;

/**
 * Client sends this packet every 10 seconds after connecting to chat server
 * 
 * @author Neon
 */
public class CM_PING extends AionClientPacket {

	@Override
	protected void readImpl() {
		readB(16); // 0
	}

	@Override
	protected void runImpl() {
	}
}
