package com.aionemu.gameserver.network.loginserver.serverpackets;

import com.aionemu.gameserver.network.loginserver.LoginServerConnection;
import com.aionemu.gameserver.network.loginserver.LsServerPacket;

/**
 * @author KID
 */
public class SM_MACBAN_CONTROL extends LsServerPacket {

	private final byte type;
	private final String address;
	private final String details;
	private final long time;

	public SM_MACBAN_CONTROL(byte type, String address, long time, String details) {
		this.type = type;
		this.address = address;
		this.time = time;
		this.details = details;
	}

	@Override
	protected void writeImpl(LoginServerConnection con) {
		writeC(type);
		writeS(address);
		writeS(details);
		writeQ(time);
	}
}
