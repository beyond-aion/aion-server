package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_CHAT_WINDOW;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.utils.ChatUtil;
import com.aionemu.gameserver.world.World;

/**
 * @author ginho1, Neon
 */
public class CM_CHAT_GROUP_INFO extends AionClientPacket {

	private String playerName;

	@Override
	protected void readImpl() {
		playerName = readS();
		readD(); // groupId (always 0 in 4.8)
	}

	@Override
	protected void runImpl() {
		String realName = ChatUtil.getRealCharName(playerName);
		Player target = World.getInstance().getPlayer(realName);
		if (target == null) {
			// send a message for clear feedback (retail sends SM_CHAT_WINDOW form 4 (classId 17, level 0) here, which opens an empty group info window)
			sendPacket(SM_SYSTEM_MESSAGE.STR_NO_SUCH_USER(realName));
			return;
		}
		sendPacket(new SM_CHAT_WINDOW(target, true));
	}
}
