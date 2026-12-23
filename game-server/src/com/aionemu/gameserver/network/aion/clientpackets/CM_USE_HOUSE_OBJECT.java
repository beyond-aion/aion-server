package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.model.gameobjects.HouseObject;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.world.World;

/**
 * @author Rolandas
 */
public class CM_USE_HOUSE_OBJECT extends AionClientPacket {

	int itemObjectId;

	@Override
	protected void readImpl() {
		itemObjectId = readD();
	}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();
		if (player == null)
			return;

		VisibleObject visObject = World.getInstance().findVisibleObject(itemObjectId);
		if (visObject == null)
			return;
		if (visObject instanceof HouseObject<?>) {
			((HouseObject<?>) visObject).getController().onDialogRequest(player);
		}
	}

}
