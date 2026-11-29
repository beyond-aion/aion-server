package com.aionemu.chatserver.network.aion.clientpackets;

import com.aionemu.chatserver.network.aion.AionClientPacket;

/**
 * @author Neon
 */
public class CM_PLAYER_INFO extends AionClientPacket {

	@SuppressWarnings("unused")
	private int classId, level;
	@SuppressWarnings("unused")
	private byte[] unk;

	@Override
	protected void readImpl() {
		classId = readD();
		readC(); // 0
		level = readD();
		unk = readB(135);
	}

	@Override
	protected void runImpl() {
		// TODO Find out what other information is sent, maybe handle it if it's useful
	}
}
