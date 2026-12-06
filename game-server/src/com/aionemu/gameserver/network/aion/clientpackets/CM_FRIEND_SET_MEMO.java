package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.model.gameobjects.player.Friend;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.services.SocialService;
import com.aionemu.gameserver.utils.audit.AuditLogger;

/**
 * @author ginho1
 */
public class CM_FRIEND_SET_MEMO extends AionClientPacket {

	private static final int MAX_MEMO_LENGTH = 20;

	private String targetName;
	private String memo;

	@Override
	protected void readImpl() {
		targetName = readS();
		memo = readS();
	}

	@Override
	protected void runImpl() {
		Player activePlayer = getConnection().getActivePlayer();
		if (memo.length() > MAX_MEMO_LENGTH) {
			AuditLogger.log(activePlayer, "sent friend memo with " + memo.length() + " chars (the client only allows " + MAX_MEMO_LENGTH + ")");
			return;
		}
		Friend friend = activePlayer.getFriendList().getFriend(targetName);
		if (friend == null) {
			sendPacket(SM_SYSTEM_MESSAGE.STR_BUDDYLIST_NOT_IN_LIST());
		} else {
			SocialService.setFriendMemo(activePlayer, friend, memo);
		}
	}
}
