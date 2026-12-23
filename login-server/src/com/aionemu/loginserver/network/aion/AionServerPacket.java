package com.aionemu.loginserver.network.aion;

import com.aionemu.commons.network.packet.BaseServerPacket;
import com.aionemu.loginserver.network.aion.serverpackets.*;

/**
 * Base class for every LS -> Aion Server Packet.
 * 
 * @author -Nemesiss-
 */
public abstract class AionServerPacket extends BaseServerPacket<LoginConnection> {

	static {
		register(0, SM_INIT.class); // AC_PROTOCOL_VER
		register(1, SM_LOGIN_FAIL.class); // AC_LOGIN_FAIL
		register(2, SM_ACCOUNT_BANNED.class); // AC_BLOCKED_ACCOUNT
		register(3, SM_LOGIN_OK.class); // AC_LOGIN_OK
		register(4, SM_SERVER_LIST.class); // AC_SEND_SERVER_LIST
		// register(5, ); // AC_SEND_SERVER_FAIL
		register(6, SM_PLAY_FAIL.class); // AC_PLAY_FAIL
		register(7, SM_PLAY_OK.class); // AC_PLAY_OK
		register(8, SM_ACCOUNT_KICK.class); // AC_ACCOUNT_KICKED
		register(9, SM_ACCOUNT_BANNED_2.class); // AC_BLOCKED_ACCOUNT_WITH_MSG
		// register(10, ); // AC_SCCHECK_REQ
		register(11, SM_AUTH_GG.class); // AC_GAMEGUARD
		register(12, SM_UPDATE_SESSION.class); // AC_UPDATE_SESSION_ACK
		// register(13, ); // AC_OTPCHECK_REQ
		// register(14, ); // AC_AUX_AUTHENTICATION_REQ
		// register(15, ); // AC_TELEPHONEAUTH_STARTED
		// register(16, ); // AC_2ND_PASSWORD_CHECK_REQ
		// register(17, ); // AC_UNKNOWN_17
		// register(18, ); // AC_UNKNOWN_18
		// register(19, ); // AC_IOVATION_CHECK_REQ
	}
}
