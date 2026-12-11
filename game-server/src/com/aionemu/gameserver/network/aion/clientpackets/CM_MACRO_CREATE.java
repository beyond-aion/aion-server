package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.model.gameobjects.player.Macros;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_MACRO_RESULT;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.services.player.PlayerService;

/**
 * Request to create
 * 
 * @author SoulKeeper
 */
public class CM_MACRO_CREATE extends AionClientPacket {

	/**
	 * Macro number. Fist is 1, second is 2. Starting from 1, not from 0
	 */
	private int macroPosition;

	/**
	 * XML that represents the macro
	 */
	private String macroXML;

	/**
	 * Read macro data
	 */
	@Override
	protected void readImpl() {
		macroPosition = readUC();
		macroXML = readS();
	}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();
		if (Macros.isValidId(macroPosition)) {
			PlayerService.addMacro(player, macroPosition, macroXML);
			sendPacket(SM_MACRO_RESULT.SM_MACRO_CREATED);
		} else {
			// the client already shows the rejected macro and only drops it when the whole list gets replaced
			sendPacket(SM_SYSTEM_MESSAGE.STR_MACRO_MSG_CANNOT_REGIST());
			PlayerService.sendMacroList(player);
		}
	}
}
