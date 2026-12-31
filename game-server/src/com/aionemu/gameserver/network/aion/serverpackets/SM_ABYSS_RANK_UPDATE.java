package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * @author Nemiroff Date: 17.02.2010
 */
// TODO Rename
public class SM_ABYSS_RANK_UPDATE extends SharedServerPacket {

	private final int playerId;
	private final int action;
	private final int value;

	public SM_ABYSS_RANK_UPDATE(int action, Player player) {
		this.action = action;
		playerId = player.getObjectId();
		value = switch (action) {
			case 0 -> player.getAbyssRank().getRank().getId();
			case 1 -> player.getCurrentTeamId();
			case 2 -> player.isMentor() ? 1 : 0;
			default -> 0;
		};
	}

	@Override
	protected void writeImpl() {
		writeC(action);
		writeD(playerId);
		if (action >= 0 && action <= 2)
			writeD(value);
	}
}
