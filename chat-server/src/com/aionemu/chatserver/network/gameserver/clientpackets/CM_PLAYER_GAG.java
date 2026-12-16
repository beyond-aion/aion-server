package com.aionemu.chatserver.network.gameserver.clientpackets;

import com.aionemu.chatserver.network.gameserver.GsClientPacket;
import com.aionemu.chatserver.service.ChatService;

/**
 * @author ViAl
 */
public class CM_PLAYER_GAG extends GsClientPacket {

	private int playerId;
	private long gagTimeMillis;

	@Override
	protected void readImpl() {
		playerId = readD();
		gagTimeMillis = readQ();
	}

	@Override
	protected void runImpl() {
		ChatService.getInstance().gagPlayer(playerId, gagTimeMillis);
	}
}
