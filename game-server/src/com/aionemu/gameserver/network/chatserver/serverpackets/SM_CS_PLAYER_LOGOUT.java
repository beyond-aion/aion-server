package com.aionemu.gameserver.network.chatserver.serverpackets;

import com.aionemu.gameserver.network.chatserver.ChatServerConnection;
import com.aionemu.gameserver.network.chatserver.CsServerPacket;

/**
 * @author ATracer
 */
public class SM_CS_PLAYER_LOGOUT extends CsServerPacket {

	private final int playerId;

	public SM_CS_PLAYER_LOGOUT(int playerId) {
		this.playerId = playerId;
	}

	@Override
	protected void writeImpl(ChatServerConnection con) {
		writeD(playerId);
	}
}
