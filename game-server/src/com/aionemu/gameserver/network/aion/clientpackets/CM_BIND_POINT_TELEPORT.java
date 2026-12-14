package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.model.actions.HotspotAction;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.utils.audit.AuditLogger;

/**
 * @author ginho1
 */
public class CM_BIND_POINT_TELEPORT extends AionClientPacket {

	private HotspotAction action;
	private int actionId;
	private int locId;
	private long kinah;

	@Override
	protected void readImpl() {
		actionId = readUC();
		action = HotspotAction.getById(actionId);
		if (action == HotspotAction.START) {
			locId = readD();
			kinah = readQ();
		}
	}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();
		switch (action) {
			case START -> player.getHotspot().start(locId, kinah);
			case CANCEL -> player.getHotspot().cancel();
			case null, default -> AuditLogger.log(player, "Invalid hotspot action " + actionId);
		}
	}
}
