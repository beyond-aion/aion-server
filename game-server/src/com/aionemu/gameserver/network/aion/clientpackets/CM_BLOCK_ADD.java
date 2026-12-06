package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.player.PlayerCommonData;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_BLOCK_RESPONSE;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.services.SocialService;
import com.aionemu.gameserver.services.player.PlayerService;
import com.aionemu.gameserver.utils.Util;
import com.aionemu.gameserver.utils.audit.AuditLogger;

/**
 * @author Ben
 */
public class CM_BLOCK_ADD extends AionClientPacket {

	private static final int MAX_REASON_LENGTH = CM_CHAT_MESSAGE_PUBLIC.MAX_MESSAGE_LENGTH - 6; // chat command /block <name> <reason> (/차단 in Korean)
	private static final int MAX_DB_REASON_LENGTH = 100;

	private String targetName;
	private String reason;

	@Override
	protected void readImpl() {
		targetName = readS();
		reason = readS();
	}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();
		if (reason.length() > MAX_REASON_LENGTH) {
			AuditLogger.log(player, "sent block reason with " + reason.length() + " chars (the /block command only allows " + MAX_REASON_LENGTH + ")");
			return;
		}
		if (reason.length() > MAX_DB_REASON_LENGTH)
			reason = reason.substring(0, MAX_DB_REASON_LENGTH);
		if (player.getName().equalsIgnoreCase(targetName)) {
			sendPacket(new SM_BLOCK_RESPONSE(SM_BLOCK_RESPONSE.CANT_BLOCK_SELF, targetName));
			return;
		}
		if (player.getBlockList().isFull()) {
			sendPacket(new SM_BLOCK_RESPONSE(SM_BLOCK_RESPONSE.LIST_FULL, targetName));
			return;
		}
		PlayerCommonData target = PlayerService.getOrLoadPlayerCommonData(Util.convertName(targetName));
		if (target == null)
			sendPacket(new SM_BLOCK_RESPONSE(SM_BLOCK_RESPONSE.TARGET_NOT_FOUND, targetName));
		else if (player.getFriendList().getFriend(target.getPlayerObjId()) != null)
			sendPacket(SM_SYSTEM_MESSAGE.STR_BLOCKLIST_NO_BUDDY());
		else if (player.getBlockList().contains(target.getPlayerObjId()))
			sendPacket(SM_SYSTEM_MESSAGE.STR_BLOCKLIST_ALREADY_BLOCKED());
		else
			SocialService.addBlockedUser(player, target, reason);
	}
}
