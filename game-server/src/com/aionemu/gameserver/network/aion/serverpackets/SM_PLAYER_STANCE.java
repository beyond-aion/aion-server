package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * @author prix
 */
public class SM_PLAYER_STANCE extends SharedServerPacket {

	private final int playerId;
	private final int state;

	public SM_PLAYER_STANCE(Player player, int state) {
		playerId = player.getObjectId();
		this.state = state; // 0 = off, 1 = block, flight, glide, jump, etc.
		// 2 = stationary object
	}

	@Override
	protected void writeImpl() {
		writeD(playerId);
		writeC(state);
	}
}
