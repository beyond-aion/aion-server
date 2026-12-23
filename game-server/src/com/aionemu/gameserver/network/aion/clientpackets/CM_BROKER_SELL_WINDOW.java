package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.services.BrokerService;

/**
 * @author ginho1
 */
public class CM_BROKER_SELL_WINDOW extends AionClientPacket {

	private int itemUniqueId;

	@Override
	protected void readImpl() {
		this.itemUniqueId = readD();
	}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();

		if (player.isTrading())
			return;

		BrokerService.getInstance().showSellWindow(player, itemUniqueId);
	}
}
