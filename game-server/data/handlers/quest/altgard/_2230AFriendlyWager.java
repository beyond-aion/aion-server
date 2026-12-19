package quest.altgard;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.serverpackets.SM_QUEST_ACTION.AbandonReason;
import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.services.QuestService;

/**
 * @author HellBoy, Majka
 */
public class _2230AFriendlyWager extends AbstractQuestHandler {

	private final static int questDropItemId = 182203223; // Mosbear Tusks
	private final static int questStartNpcId = 203621; // Shania
	private final static int questDurationTime = 1800; // Duration time of the quest 1800

	public _2230AFriendlyWager() {
		super(2230);
	}

	@Override
	public void register() {
		qe.registerQuestNpc(questStartNpcId).addOnQuestStart(questId);
		qe.registerQuestNpc(questStartNpcId).addOnTalkEvent(questId);
		qe.registerOnQuestTimerEnd(questId);
		qe.registerOnLogOut(questId);
	}

	@Override
	public boolean onDialogEvent(QuestEnv env) {
		final Player player = env.getPlayer();
		int targetId = env.getTargetId();

		QuestState qs = player.getQuestStateList().getQuestState(questId);
		int dialogActionId = env.getDialogActionId();

		if (targetId == questStartNpcId) {
			if (qs == null || qs.isStartable()) {

				switch (dialogActionId) {
					case QUEST_ACCEPT_1:
						if (QuestService.startQuest(env)) {
							QuestService.questTimerStart(env, questDurationTime);
							return sendQuestDialog(env, 1003);
						}
						break;
					case QUEST_SELECT:
						return sendQuestDialog(env, 1011);
					default:
						return sendQuestStartDialog(env);
				}
			} else if (qs.getStatus() == QuestStatus.START) {
				switch (dialogActionId) {
					case QUEST_SELECT:
						return sendQuestDialog(env, 2375);
					case SETPRO1:
						return closeDialogWindow(env);
					case CHECK_USER_HAS_QUEST_ITEM:
						if (player.getController().getQuestTimers().getVisibleQuestId() != questId) { // the timer is gone without an expiry event
							failQuest(env);
							return closeDialogWindow(env);
						}
						if (QuestService.collectItemCheck(env, true)) {
							qs.setStatus(QuestStatus.REWARD);
							updateQuestStatus(env);
							QuestService.questTimerEnd(env);
							return sendQuestDialog(env, 5);
						}
						return sendQuestDialog(env, 2716);
				}
			} else if (qs.getStatus() == QuestStatus.REWARD) {
				return sendQuestEndDialog(env);
			}
		}
		return false;
	}

	@Override
	public boolean onQuestTimerEndEvent(QuestEnv env) {
		return failQuest(env);
	}

	@Override
	public boolean onLogOutEvent(QuestEnv env) {
		return failQuest(env);
	}

	/**
	 * A failed wager drops the quest, a new attempt starts with accepting it again. The collected tusks are taken as well, retail keeps them
	 * (they are not quest work items there), which would let the next attempt be handed in right after accepting. To match retail, drop the
	 * {@link #removeQuestItem} call.
	 */
	private boolean failQuest(QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs == null || qs.getStatus() != QuestStatus.START)
			return false;
		removeQuestItem(env, questDropItemId, player.getInventory().getItemCountByItemId(questDropItemId));
		QuestService.abandonQuest(player, questId, AbandonReason.REMOVED_BY_QUEST);
		return true;
	}
}
