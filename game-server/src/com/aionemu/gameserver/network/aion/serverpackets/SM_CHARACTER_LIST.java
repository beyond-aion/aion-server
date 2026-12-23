package com.aionemu.gameserver.network.aion.serverpackets;

import java.util.List;

import com.aionemu.gameserver.model.account.Account;
import com.aionemu.gameserver.network.aion.AionConnection;

/**
 * In this packet Server is sending Character List to client.
 * 
 * @author Nemesiss, AEJTester, Neon
 */
public class SM_CHARACTER_LIST extends AbstractPlayerInfoPacket {

	/**
	 * PlayOk2 - we dont care...
	 */
	private final int playOk2;
	private final List<CharacterInfo> characters;

	public SM_CHARACTER_LIST(Account account, int playOk2) {
		this.playOk2 = playOk2;
		this.characters = account.getPlayerAccDataList().stream().map(CharacterInfo::load).toList();
	}

	@Override
	protected void writeImpl(AionConnection con) {
		writeD(playOk2);
		writeC(characters.size()); // character count
		for (CharacterInfo character : characters) {
			writePlayerInfo(character, con);
		}
	}
}
