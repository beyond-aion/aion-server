package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_TIME_CHECK;

/**
 * I dont know what this packet is doing - probably its ping/pong packet
 * 
 * @author -Nemesiss-
 */
public class CM_TIME_CHECK extends AionClientPacket {

	/**
	 * Nano time / 1000000
	 */
	private int nanoTime;

	@Override
	protected void readImpl() {
		nanoTime = readD();
	}

	@Override
	protected void runImpl() {
		// int timeNow = (int) (System.nanoTime() / 1000000);
		// int diff = timeNow - nanoTime;
		// System.out.println("CM_TIME_CHECK: " + nanoTime + " =?= " + timeNow + " dif: " + diff);
		sendPacket(new SM_TIME_CHECK(nanoTime));
	}
}
