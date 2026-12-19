package com.aionemu.gameserver.network.aion.serverpackets;

import java.util.List;
import java.util.function.Function;

import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.AionServerPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_QUEST_LIST.ListOwner;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.utils.collections.ListPart;

/**
 * The quests the player has completed, with how often. Long lists are split over several packets, the first one replaces the client's list and
 * the others add to it.
 *
 * @author MrPoke, Neon
 */
public class SM_QUEST_COMPLETED_LIST extends AionServerPacket {

	public static final int STATIC_BODY_SIZE = 4;
	public static final Function<QuestState, Integer> DYNAMIC_BODY_PART_SIZE_CALCULATOR = (questState) -> 6;

	private final ListOwner listOwner;
	private final int partIndex;
	private final boolean lastPart;
	private final List<QuestState> questStates;

	public SM_QUEST_COMPLETED_LIST(ListPart<QuestState> part) {
		this(ListOwner.SELF, part.getPartNo() - 1, part.isLast(), part);
	}

	/**
	 * @param partIndex
	 *          0 replaces the client's list, later parts add to it
	 * @param lastPart
	 *          the client updates its windows after the last part
	 */
	public SM_QUEST_COMPLETED_LIST(ListOwner listOwner, int partIndex, boolean lastPart, List<QuestState> questStates) {
		this.listOwner = listOwner;
		this.partIndex = partIndex;
		this.lastPart = lastPart;
		this.questStates = questStates;
	}

	@Override
	protected void writeImpl(AionConnection con) {
		writeC(listOwner.getId());
		writeC(partIndex);
		writeH(lastPart ? -questStates.size() : questStates.size());
		for (QuestState qs : questStates) {
			writeD(qs.getQuestId());
			writeC(cappedCompleteCount(qs));
			writeC(completionsSinceRepeatReset(qs)); // the client only reads it for the list of an inspected player
		}
	}

	/**
	 * The client expects the completions since the last daily or weekly reset. We only know if the next reset is still to come, which allows one
	 * completion per reset.
	 */
	private static int completionsSinceRepeatReset(QuestState qs) {
		if (!DataManager.QUEST_DATA.getQuestById(qs.getQuestId()).isTimeBased())
			return cappedCompleteCount(qs);
		return qs.getNextRepeatTime() != null && System.currentTimeMillis() < qs.getNextRepeatTime().getTime() ? 1 : 0;
	}

	private static int cappedCompleteCount(QuestState qs) {
		return Math.min(qs.getCompleteCount(), 255);
	}
}
