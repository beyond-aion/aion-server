package com.aionemu.gameserver.network.aion.serverpackets;

import java.util.Map;
import java.util.Map.Entry;

import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.AionServerPacket;

/**
 * @author MrPoke, Rolandas, Neon
 */
public class SM_NEARBY_QUESTS extends AionServerPacket {

	private static final int notYetAvailableBit = 1 << 17;
	private final int partIndex;
	private final boolean lastPart;
	private final Map<Integer, Integer> nearbyQuestList;

	/**
	 * The client keeps up to 555 quests, so they always fit into one part.
	 */
	public SM_NEARBY_QUESTS(Map<Integer, Integer> nearbyQuestList) {
		this(0, true, nearbyQuestList);
	}

	/**
	 * @param partIndex
	 *          0 replaces the client's list, later parts add to it
	 * @param lastPart
	 *          the client refreshes its quest markers after the last part
	 */
	public SM_NEARBY_QUESTS(int partIndex, boolean lastPart, Map<Integer, Integer> nearbyQuestList) {
		this.partIndex = partIndex;
		this.lastPart = lastPart;
		this.nearbyQuestList = nearbyQuestList;
	}

	@Override
	protected void writeImpl(AionConnection con) {
		writeC(partIndex);
		writeH(lastPart ? -nearbyQuestList.size() : nearbyQuestList.size());
		for (Entry<Integer, Integer> nearbyQuest : nearbyQuestList.entrySet()) {
			int questId = nearbyQuest.getKey();
			if (nearbyQuest.getValue() > 0)
				questId |= notYetAvailableBit; // for transparent/grey quest marker above npc's head
			writeD(questId);
		}
	}
}
