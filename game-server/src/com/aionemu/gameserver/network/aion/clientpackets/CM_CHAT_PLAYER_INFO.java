package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_CHAT_WINDOW;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.utils.ChatUtil;
import com.aionemu.gameserver.world.World;

/**
 * @author prix, Neon
 */
public class CM_CHAT_PLAYER_INFO extends AionClientPacket {

	private String targetName;

	@Override
	protected void readImpl() {
		targetName = readS();
	}

	@Override
	protected void runImpl() {
		if (targetName.isEmpty() || targetName.length() > 25)
			return;
		Player target = World.getInstance().getPlayer(ChatUtil.getRealCharName(targetName));
		if (target == null)
			sendPacket(SM_SYSTEM_MESSAGE.STR_MSG_ASK_PCINFO_LOGOFF());
		else if (target.getRace() != getConnection().getActivePlayer().getRace())
			sendPacket(SM_SYSTEM_MESSAGE.STR_MSG_ASK_PCINFO_OTHER_RACE());
		else
			sendPacket(new SM_CHAT_WINDOW(target, false));
	}
}
