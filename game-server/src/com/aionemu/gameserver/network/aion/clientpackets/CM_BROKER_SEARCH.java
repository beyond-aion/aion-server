package com.aionemu.gameserver.network.aion.clientpackets;

import java.util.ArrayList;
import java.util.List;

import com.aionemu.gameserver.model.DialogAction;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.services.BrokerService;
import com.aionemu.gameserver.utils.audit.AuditLogger;

/**
 * @author namedrisk
 */
public class CM_BROKER_SEARCH extends AionClientPacket {

	private int brokerObjId;
	private byte sortType;
	private int page;
	private int mask;
	private List<Integer> itemList;

	@Override
	protected void readImpl() {
		brokerObjId = readD();
		sortType = readC(); // 1 - name; 2 - level; 4 - totalPrice; 6 - price for piece
		page = readUH();
		mask = readUH();
		int itemCount = checkCount(readUH(), 4);
		itemList = new ArrayList<>(itemCount);
		for (int index = 0; index < itemCount; index++)
			itemList.add(readD());
	}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();
		if (!player.isTargetingNpcWithFunctionNearby(brokerObjId, DialogAction.OPEN_VENDOR)) {
			AuditLogger.log(player, "tried to search for items in broker without targeting a broker in range");
			return;
		}
		BrokerService.getInstance().showRequestedItems(player, mask, sortType, page, itemList);
	}
}
