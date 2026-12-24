package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * @author Sweetkr
 */
public class SM_TARGET_UPDATE extends SharedServerPacket {

	private Player player;

	public SM_TARGET_UPDATE(Player player) {
		this.player = player;
	}

	@Override
	protected void writeImpl() {
		writeD(player.getObjectId());
		writeD(player.getTarget() == null ? 0 : player.getTarget().getObjectId());
	}
}
