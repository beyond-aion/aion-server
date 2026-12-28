package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * @author Sweetkr
 */
public class SM_TARGET_UPDATE extends SharedServerPacket {

	private final int playerId;
	private final int targetId;

	public SM_TARGET_UPDATE(Player player) {
		playerId = player.getObjectId();
		VisibleObject target = player.getTarget();
		targetId = target == null ? 0 : target.getObjectId();
	}

	@Override
	protected void writeImpl() {
		writeD(playerId);
		writeD(targetId);
	}
}
