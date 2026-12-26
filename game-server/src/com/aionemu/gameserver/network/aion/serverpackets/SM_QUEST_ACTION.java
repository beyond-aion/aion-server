package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.AionServerPacket;
import com.aionemu.gameserver.questEngine.model.QuestState;

/**
 * Changes one quest on the client. The first byte says what happens to it, the quest id always follows.
 *
 * @author VladimirZ
 */
public class SM_QUEST_ACTION extends AionServerPacket {

	private static final int NPC_FACTION_QUEST_OFFERED = 1;
	private static final int NPC_FACTION_QUEST_REMOVED = 2;
	private static final int INSTANCE_TIMER_ID_BIT = 1 << 31; // keeps instance timer ids apart from quest ids

	private final ActionType actionType;
	private final int questId;
	// ADD and UPDATE
	private int status;
	private int progress;
	private int branch;
	// ABANDON
	private AbandonReason abandonReason;
	// ADD
	private boolean selectInJournal;
	// TIMER
	private int timerSeconds;
	private TimerStyle timerStyle;
	// SHARE
	private int sharerObjectId;
	private boolean shareInAlliance;
	// NPC_FACTION_QUEST
	private int npcFactionAction;

	private SM_QUEST_ACTION(ActionType actionType, int questId) {
		this.actionType = actionType;
		this.questId = questId;
	}

	public static SM_QUEST_ACTION add(QuestState quest) {
		return add(quest, false);
	}

	public static SM_QUEST_ACTION add(QuestState quest, boolean selectInJournal) {
		SM_QUEST_ACTION packet = withState(ActionType.ADD, quest);
		packet.selectInJournal = selectInJournal;
		return packet;
	}

	public static SM_QUEST_ACTION update(QuestState quest) {
		return withState(ActionType.UPDATE, quest);
	}

	public static SM_QUEST_ACTION abandon(int questId) {
		return abandon(questId, AbandonReason.GIVEN_UP);
	}

	public static SM_QUEST_ACTION abandon(int questId, AbandonReason reason) {
		SM_QUEST_ACTION packet = new SM_QUEST_ACTION(ActionType.ABANDON, questId);
		packet.abandonReason = reason;
		return packet;
	}

	/**
	 * Shows the quest timer, or removes it if the time is 0.
	 */
	public static SM_QUEST_ACTION questTimer(int questId, int timeInSeconds) {
		return timer(questId, timeInSeconds, TimerStyle.QUEST);
	}

	/**
	 * Shows the time limit of an instance, or removes it if the time is 0. The client shows one timer at a time and only accepts changes to the
	 * one it shows, so removing it needs the same instance id.
	 */
	public static SM_QUEST_ACTION instanceTimer(int instanceId, int timeInSeconds) {
		return instanceTimer(instanceId, timeInSeconds, TimerStyle.INSTANCE);
	}

	/**
	 * @param style
	 *          how the client draws the timer, removing it needs the style it was shown with
	 */
	public static SM_QUEST_ACTION instanceTimer(int instanceId, int timeInSeconds, TimerStyle style) {
		return timer(INSTANCE_TIMER_ID_BIT | instanceId, timeInSeconds, style);
	}

	/**
	 * Shows a question window that asks to share the quest with the packet receiver.
	 */
	public static SM_QUEST_ACTION shareOffer(int questId, int sharerObjectId, boolean shareInAlliance) {
		SM_QUEST_ACTION packet = new SM_QUEST_ACTION(ActionType.SHARE, questId);
		packet.sharerObjectId = sharerObjectId;
		packet.shareInAlliance = shareInAlliance;
		return packet;
	}

	/**
	 * Adds the quest to the npc faction quests the client lists.
	 */
	public static SM_QUEST_ACTION npcFactionQuestOffered(int questId) {
		return npcFactionQuest(questId, NPC_FACTION_QUEST_OFFERED);
	}

	/**
	 * Removes the quest from the npc faction quests the client lists, when the player leaves the faction.
	 */
	public static SM_QUEST_ACTION npcFactionQuestRemoved(int questId) {
		return npcFactionQuest(questId, NPC_FACTION_QUEST_REMOVED);
	}

	private static SM_QUEST_ACTION withState(ActionType actionType, QuestState quest) {
		SM_QUEST_ACTION packet = new SM_QUEST_ACTION(actionType, quest.getQuestId());
		packet.status = quest.getStatus().value();
		packet.progress = quest.getQuestVars().getQuestVars();
		packet.branch = quest.getBranch();
		return packet;
	}

	private static SM_QUEST_ACTION timer(int timerId, int timeInSeconds, TimerStyle style) {
		SM_QUEST_ACTION packet = new SM_QUEST_ACTION(ActionType.TIMER, timerId);
		packet.timerSeconds = timeInSeconds;
		packet.timerStyle = style;
		return packet;
	}

	private static SM_QUEST_ACTION npcFactionQuest(int questId, int action) {
		SM_QUEST_ACTION packet = new SM_QUEST_ACTION(ActionType.NPC_FACTION_QUEST, questId);
		packet.npcFactionAction = action;
		return packet;
	}

	@Override
	protected void writeImpl(AionConnection con) {
		writeC(actionType.id);
		writeD(questId);
		switch (actionType) {
			case ADD:
				writeH(status);
				writeD(progress); // all six quest vars
				writeH(branch);
				writeC(selectInJournal ? 1 : 0);
				break;
			case UPDATE:
				writeH(status);
				writeD(progress); // all six quest vars
				writeH(branch);
				break;
			case ABANDON:
				writeD(abandonReason.id);
				break;
			case TIMER:
				writeD(timerSeconds); // 0 removes the timer
				writeC(timerStyle.id);
				break;
			case SHARE:
				writeD(sharerObjectId);
				writeD(shareInAlliance ? 1 : 0);
				break;
			case NPC_FACTION_QUEST:
				writeD(npcFactionAction);
				break;
		}
	}

	/**
	 * Why a quest left the journal. The client reports a quest its script took away differently from the other cases.
	 */
	public enum AbandonReason {
		/** The player gave up the quest, left the quest's faction or lost the item that gave the quest */
		GIVEN_UP(0),
		/** The quest took itself away, for example when the player lost a bet */
		REMOVED_BY_QUEST(1),
		/** The player gave up the expert or master status of the quest's craft */
		CRAFT_STATUS_RELINQUISHED(2);

		private final int id;

		AbandonReason(int id) {
			this.id = id;
		}
	}

	/**
	 * How the client draws a timer. The values are the ones the quest and instance scripts pass, what each looks like isn't known.
	 */
	public enum TimerStyle {
		/** Quest timers */
		QUEST(1),
		/** Only used for the boss time limit in Beshmundir Temple */
		INSTANCE_BOSS(3),
		/** Instance time limits */
		INSTANCE(5);

		private final byte id;

		TimerStyle(int id) {
			this.id = (byte) id;
		}
	}

	private enum ActionType {
		ADD(1),
		UPDATE(2),
		ABANDON(3),
		TIMER(4),
		SHARE(5),
		NPC_FACTION_QUEST(6),
		/**
		 * Puts a quest back into the client's list of quests that can be taken on the map. Only used for quests that the whole server can take a
		 * limited number of times ({@code max_count_limitedquest} and {@code count_recover_limitedquest} in the client's quest data).
		 */
		LIMITED_QUEST_AVAILABLE(11),
		/**
		 * Sent to all players of the world once the last of a limited quest was taken. The client removes it from the quests that can be taken on
		 * the map.
		 * <p>
		 * Not sent: in 4.8 only the test quests 9645, 9661 and 9663 and the level 99 quests 13816 and 23816 have a limit, so the server doesn't
		 * keep one.
		 */
		LIMITED_QUEST_TAKEN_UP(12);

		private final int id;

		ActionType(int id) {
			this.id = id;
		}
	}
}
