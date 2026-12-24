package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionConnection;

/**
 * The status of a player shown to a GM. Apart from its header it is identical to {@link SM_STATS_INFO}.
 *
 * @author Yeats.
 */
public class SM_GM_SHOW_PLAYER_STATUS extends SM_STATS_INFO {

	public SM_GM_SHOW_PLAYER_STATUS(Player player) {
		super(player);
	}

	@Override
	protected void writeImpl(AionConnection con) {
		writeS(player.getName());
		writeQ(0);
		writeQ(0);
		writeQ(0);
		writeQ(0);
		writeQ(0);
		writeQ(0);
		writeQ(0);
		writeQ(0);
		writeQ(0);
		writeQ(0);
		writeQ(0);
		writeQ(0);
		writeD(0);
		writeC(0);
		writeStats();
	}
}
