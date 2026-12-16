package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.model.gameobjects.player.BlockedPlayer;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.services.SocialService;
import com.aionemu.gameserver.utils.audit.AuditLogger;

/**
 * @author Ben
 */
public class CM_BLOCK_SET_REASON extends AionClientPacket {

	private static final int MAX_REASON_LENGTH = 20;

	private String targetName;
	private String reason;

	@Override
	protected void readImpl() {
		targetName = readS();
		reason = readS();

	}

	@Override
	protected void runImpl() {
		Player activePlayer = getConnection().getActivePlayer();
		if (reason.length() > MAX_REASON_LENGTH) {
			AuditLogger.log(activePlayer, "sent block reason with " + reason.length() + " chars (the client only allows " + MAX_REASON_LENGTH + ")");
			return;
		}
		BlockedPlayer target = activePlayer.getBlockList().getBlockedPlayer(targetName);

		if (target == null)
			sendPacket(SM_SYSTEM_MESSAGE.STR_BLOCKLIST_NOT_IN_LIST());
		else {
			SocialService.setBlockedReason(activePlayer, target, reason);
		}
	}
}
