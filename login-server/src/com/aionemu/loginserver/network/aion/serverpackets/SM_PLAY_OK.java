package com.aionemu.loginserver.network.aion.serverpackets;

import com.aionemu.loginserver.network.aion.AionServerPacket;
import com.aionemu.loginserver.network.aion.LoginConnection;
import com.aionemu.loginserver.network.aion.SessionKey;

/**
 * @author -Nemesiss-
 */
public class SM_PLAY_OK extends AionServerPacket {

	private final int playOk1;
	private final int playOk2;
	private final int serverId;

	public SM_PLAY_OK(SessionKey key, byte serverId) {
		this.playOk1 = key.playOk1;
		this.playOk2 = key.playOk2;
		this.serverId = serverId;
	}

	@Override
	protected void writeImpl(LoginConnection con) {
		writeD(playOk1);
		writeD(playOk2);
		writeC(serverId);
	}
}
