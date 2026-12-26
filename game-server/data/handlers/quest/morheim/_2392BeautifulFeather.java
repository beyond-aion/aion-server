package quest.morheim;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;

/**
 * @author Cheatkiller
 */
public class _2392BeautifulFeather extends AbstractQuestHandler {

	public _2392BeautifulFeather() {
		super(2392);
	}

	@Override
	public void register() {
		qe.registerQuestNpc(798085).addOnQuestStart(questId);
		qe.registerQuestNpc(798085).addOnTalkEvent(questId);
	}

	@Override
	public boolean onDialogEvent(QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		int dialogActionId = env.getDialogActionId();
		int targetId = env.getTargetId();

		if (qs == null || qs.isStartable()) {
			if (targetId == 798085) {
				if (dialogActionId == QUEST_SELECT) {
					return sendQuestDialog(env, 4762);
				} else {
					return sendQuestStartDialog(env);
				}
			}
		} else if (qs.getStatus() == QuestStatus.START) {
			if (targetId == 798085) {
				if (dialogActionId == QUEST_SELECT) {
					return sendQuestDialog(env, 1011);
				} else if (dialogActionId == SETPRO1) {
					return handOver(env, 182204159, 1);
				} else if (dialogActionId == SETPRO2) {
					return handOver(env, 182204160, 2);
				} else if (dialogActionId == SETPRO3) {
					return handOver(env, 182204161, 3);
				}
			}
		} else if (qs.getStatus() == QuestStatus.REWARD) {
			if (targetId == 798085)
				return sendQuestEndDialog(env);
		}
		return false;
	}

	private boolean handOver(QuestEnv env, int itemId, int choice) {
		Player player = env.getPlayer();
		if (player.getInventory().getItemCountByItemId(itemId) == 0)
			return sendQuestDialog(env, 1097);
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		qs.setQuestVar(choice);
		qs.chooseReward(choice - 1);
		qs.setStatus(QuestStatus.REWARD);
		updateQuestStatus(env);
		for (int questItemId : new int[] { 182204159, 182204160, 182204161 })
			removeQuestItem(env, questItemId, 1);
		return sendQuestDialog(env, choice + 4);
	}
}
