package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.network.aion.SharedServerPacket;
import com.aionemu.gameserver.services.GameTimeService;

/**
 * Sends the current time in the server in minutes since 1/1/00 00:00:00
 * 
 * @author Ben
 */
public class SM_GAME_TIME extends SharedServerPacket {

	private final int minutes = GameTimeService.getInstance().getGameTime().getTime();

	@Override
	protected void writeImpl() {
		writeD(minutes);
	}
}
