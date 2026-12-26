package com.aionemu.loginserver.network.aion.serverpackets;

import com.aionemu.loginserver.network.aion.AionAuthResponse;
import com.aionemu.loginserver.network.aion.AionServerPacket;
import com.aionemu.loginserver.network.aion.LoginConnection;

/**
 * @author KID
 */
public class SM_LOGIN_FAIL extends AionServerPacket {

	private final AionAuthResponse response;

	public SM_LOGIN_FAIL(AionAuthResponse response) {
		this.response = response;
	}

	@Override
	protected void writeImpl(LoginConnection con) {
		writeC(response.getId());
	}
}
