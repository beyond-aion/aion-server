package com.aionemu.gameserver.network.aion.serverpackets;

import java.util.List;

import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.AionServerPacket;
import com.aionemu.gameserver.questEngine.model.QuestState;

/**
 * The quests the player is working on, sent on login. The client keeps up to 266 of them, so they always fit into one part.
 */
public class SM_QUEST_LIST extends AionServerPacket {

	/**
	 * Which of the client's quest lists the packet fills. {@link SM_QUEST_COMPLETED_LIST} uses it too.
	 */
	public enum ListOwner {
		/**
		 * The list of another player, which a GM looks at.
		 */
		INSPECTED_PLAYER(0),
		SELF(1);

		private final byte id;

		ListOwner(int id) {
			this.id = (byte) id;
		}

		public byte getId() {
			return id;
		}
	}

	/**
	 * Quest scripts can store a byte with a quest, such as the reward group or the number of tries. The client only keeps it, our handlers
	 * use quest vars for this.
	 */
	private static final int BRANCH = 0;

	private final ListOwner listOwner;
	private final int partIndex;
	private final boolean lastPart;
	private final List<QuestState> questStates;

	public SM_QUEST_LIST(List<QuestState> questStates) {
		this(ListOwner.SELF, 0, true, questStates);
	}

	/**
	 * @param partIndex
	 *          0 replaces the client's list, later parts add to it
	 * @param lastPart
	 *          the client updates its windows after the last part
	 */
	public SM_QUEST_LIST(ListOwner listOwner, int partIndex, boolean lastPart, List<QuestState> questStates) {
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
			writeC(qs.getStatus().value());
			writeD(qs.getQuestVars().getQuestVars()); // all six quest vars
			writeC(BRANCH);
		}
	}
}
