package com.aionemu.gameserver.network.aion.serverpackets;

import java.util.List;

import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.AionServerPacket;

/**
 * Tells the client which completed quests can be taken again, after their repeat limit was reset.
 *
 * @author Rolandas, Neon
 */
public class SM_QUEST_REPEAT extends AionServerPacket {

	private final List<Integer> repeatableQuests;

	public SM_QUEST_REPEAT(List<Integer> repeatableQuests) {
		this.repeatableQuests = repeatableQuests;
	}

	@Override
	protected void writeImpl(AionConnection con) {
		writeH(repeatableQuests.size());
		for (Integer questId : repeatableQuests)
			writeD(questId);
	}
}
