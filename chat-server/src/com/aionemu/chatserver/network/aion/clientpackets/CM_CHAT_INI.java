package com.aionemu.chatserver.network.aion.clientpackets;

import com.aionemu.chatserver.network.aion.AionClientPacket;
import com.aionemu.chatserver.network.aion.serverpackets.SM_CHAT_INI;

/**
 * @author ginho1
 */
public class CM_CHAT_INI extends AionClientPacket {

	private int msgIndex;
	@SuppressWarnings("unused")
	private int versionMajor, versionMinor;

	@Override
	protected void readImpl() {
		msgIndex = readD();
		versionMajor = readD();
		versionMinor = readD();
	}

	@Override
	protected void runImpl() {
		getConnection().sendPacket(new SM_CHAT_INI(msgIndex));
	}
}
