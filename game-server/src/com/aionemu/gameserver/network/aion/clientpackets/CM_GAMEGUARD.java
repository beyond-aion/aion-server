package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.services.antihack.AntiHackService;

public class CM_GAMEGUARD extends AionClientPacket {

	private int size;

	@Override
	protected void readImpl() {
		size = readD();
		readB(size);
	}

	@Override
	protected void runImpl() {
		AntiHackService.checkAionBin(size, getConnection());
	}
}
