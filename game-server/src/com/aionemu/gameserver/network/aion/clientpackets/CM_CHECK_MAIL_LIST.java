package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.services.mail.MailService;

/**
 * @author ginho1
 */
public class CM_CHECK_MAIL_LIST extends AionClientPacket {

	public boolean expressOnly;

	@Override
	protected void readImpl() {
		expressOnly = readC() == 1;
	}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();
		if (player != null)
			MailService.sendMailList(player, expressOnly, false);
	}

}
