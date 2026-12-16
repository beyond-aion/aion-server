package com.aionemu.loginserver.network.factories;

import com.aionemu.commons.network.packet.ClientPacketFactory;
import com.aionemu.loginserver.network.aion.AionClientPacket;
import com.aionemu.loginserver.network.aion.LoginConnection;
import com.aionemu.loginserver.network.aion.LoginConnection.State;
import com.aionemu.loginserver.network.aion.clientpackets.*;

import io.netty.buffer.ByteBuf;

/**
 * @author -Nemesiss-
 */
public class AionPacketHandlerFactory extends ClientPacketFactory<LoginConnection, AionClientPacket> {

	private static final AionPacketHandlerFactory INSTANCE = new AionPacketHandlerFactory();

	private AionPacketHandlerFactory() {
		register(0, CM_LOGIN.class, State.AUTHED_GG); // AQ_LOGIN
		// register(1, ); // AQ_SERVER_LIST removed from the 4.8 client
		register(2, CM_PLAY.class, State.AUTHED_LOGIN); // AQ_ABOUT_TO_PLAY
		// register(3, ); // AQ_LOGOUT removed from the 4.8 client
		// register(4, ); // AQ_LOGIN_MD5 removed from the 4.8 client
		register(5, CM_SERVER_LIST.class, State.AUTHED_LOGIN); // AQ_SERVER_LIST_EX
		// register(6, ); // AQ_SCCHECK
		register(7, CM_AUTH_GG.class, State.CONNECTED); // AQ_GAMEGUARD
		register(8, CM_UPDATE_SESSION.class, State.CONNECTED); // AQ_UPDATE_SESSION_REQ
		// register(9, ); // AQ_WEBSESSION_LOGIN
		// register(10, ); // AQ_OTPCHECK
		// register(11, ); // AQ_EXTERNAL_TOKEN_LOGIN
		// register(12, ); // AQ_AUX_AUTHENTICATION_ACK
		// register(16, ); // AQ_IOVATION_CHECK
		// register(18, ); // AQ_LOGIN_TOKEN
	}

	public static AionClientPacket handle(ByteBuf data, LoginConnection client) {
		return INSTANCE.createPacket(data, client);
	}
}
