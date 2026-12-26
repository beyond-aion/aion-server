package com.aionemu.chatserver.network.aion.clientpackets;

import java.nio.charset.StandardCharsets;

import com.aionemu.chatserver.network.aion.AionClientPacket;
import com.aionemu.chatserver.service.ChatService;

/**
 * @author ATracer
 */
public class CM_PLAYER_AUTH extends AionClientPacket {

	private int msgIndex;
	private int playerId;
	private byte[] token;
	private byte[] identifier;
	private String accountName;

	@Override
	protected void readImpl() {
		msgIndex = readD(); // 1
		int gameNameLength = readUH() * 2;
		readB(gameNameLength); // AION
		readD(); // 27
		readQ(); // first half of the user ID, 1 or 3
		playerId = (int) readQ(); // second half of the user ID, the game user ID
		readQ(); // 0
		int length = readUH() * 2;
		identifier = readB(length); // name@server
		int accountNameLength = readUH() * 2;
		accountName = new String(readB(accountNameLength), StandardCharsets.UTF_16LE);
		int tokenLength = readUH();
		token = readB(tokenLength);
	}

	@Override
	protected void runImpl() {
		ChatService.getInstance().registerPlayerConnection(msgIndex, playerId, token, identifier, accountName, getConnection());
	}
}
