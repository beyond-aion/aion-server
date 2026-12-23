package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.model.team.legion.Legion;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.services.LegionService;

/**
 * @author Simple, cura, Neon
 */
public class CM_LEGION_SEND_EMBLEM extends AionClientPacket {

	private int legionId;

	@Override
	protected void readImpl() {
		legionId = readD();
	}

	@Override
	protected void runImpl() {
		Legion legion = LegionService.getInstance().getLegion(legionId);
		if (legion != null)
			LegionService.getInstance().sendEmblemData(getConnection().getActivePlayer(), legion.getLegionEmblem(), legionId, legion.getName());
	}
}
