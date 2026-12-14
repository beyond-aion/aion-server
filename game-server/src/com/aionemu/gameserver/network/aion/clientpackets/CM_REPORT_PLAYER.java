package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.services.player.PlayerReportHistory;
import com.aionemu.gameserver.utils.ChatUtil;
import com.aionemu.gameserver.utils.audit.AuditLogger;
import com.aionemu.gameserver.world.World;

/**
 * @author Jego, Neon
 */
public class CM_REPORT_PLAYER extends AionClientPacket {

	private boolean requestReportCount;
	private String targetName;

	@Override
	protected void readImpl() {
		requestReportCount = readC() != 0;
		targetName = readS();
	}

	@Override
	protected void runImpl() {
		if (targetName.length() > 25)
			return;
		Player reporter = getConnection().getActivePlayer();
		PlayerReportHistory reports = reporter.getAccount().getReportHistory();
		if (requestReportCount) { // /NumberofReports
			sendPacket(SM_SYSTEM_MESSAGE.STR_MSG_ACCUSE_COUNT_INFO(Integer.toString(reports.getRemaining())));
			return;
		}
		if (targetName.isEmpty())
			return;
		Player target = World.getInstance().getPlayer(ChatUtil.getRealCharName(targetName));
		if (target == null)
			return;
		if (target.getRace() != reporter.getRace()) {
			sendPacket(SM_SYSTEM_MESSAGE.STR_MSG_DO_NOT_ACCUSE());
			return;
		}
		if (reporter.equals(target)) {
			sendPacket(SM_SYSTEM_MESSAGE.STR_INVALID_TARGET());
			return;
		}
		switch (reports.submit(target.getObjectId(), getConnection().getIP())) {
			case DUPLICATE -> sendPacket(SM_SYSTEM_MESSAGE.STR_MSG_CANNOT_ACCUSE());
			case EXHAUSTED -> sendPacket(SM_SYSTEM_MESSAGE.STR_MSG_ACCUSE_CANT_SUBMIT_BY_NO_COUNT());
			case ACCEPTED -> {
				AuditLogger.logPlayerReport(reporter, target);
				sendPacket(SM_SYSTEM_MESSAGE.STR_MSG_ACCUSE_SUBMIT(target.getName(), Integer.toString(reports.getRemaining())));
			}
		}
	}
}
