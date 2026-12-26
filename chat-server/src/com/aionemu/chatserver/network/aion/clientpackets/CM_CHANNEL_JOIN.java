package com.aionemu.chatserver.network.aion.clientpackets;

import com.aionemu.chatserver.network.aion.AionClientPacket;

/**
 * Request to join an existing private channel (via /joinchannel)
 * 
 * @author Neon
 */
public class CM_CHANNEL_JOIN extends AionClientPacket {

	@SuppressWarnings("unused")
	private int channelRequestId;
	@SuppressWarnings("unused")
	private byte[] channelIdentifier, password;

	@Override
	protected void readImpl() {
		channelRequestId = readD(); // client increases this by 1 for each request (e.g. after teleport)
		readB(16); // user ID, 0
		int identifierLength = readUH() * 2;
		channelIdentifier = readB(identifierLength); // encoded in UTF_16LE
		int passwordLength = readUH() * 2;
		password = readB(passwordLength); // encoded in UTF_16LE
	}

	@Override
	protected void runImpl() {
		// TODO see comments in CM_CHANNEL_CREATE
	}
}
