package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.services.teleport.TeleportService;

/**
 * Sent by the client when the teleport animation is done and the actual teleport should be executed.
 * 
 * @author Rolandas, Neon
 */
public class CM_TELEPORT_ANIMATION_DONE extends AionClientPacket {

	@Override
	protected void readImpl() {
	}

	@Override
	protected void runImpl() {
		TeleportService.executePendingTeleport(getConnection().getActivePlayer());
	}

}
