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
public class _2367APrizedPossession extends AbstractQuestHandler {

	public _2367APrizedPossession() {
		super(2367);
	}

	@Override
	public void register() {
		qe.registerQuestNpc(204339).addOnQuestStart(questId);
		qe.registerQuestNpc(204339).addOnTalkEvent(questId);
		qe.registerQuestNpc(798080).addOnTalkEvent(questId);
		qe.registerQuestNpc(798079).addOnTalkEvent(questId);
	}

	@Override
	public boolean onDialogEvent(QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		int dialogActionId = env.getDialogActionId();
		int targetId = env.getTargetId();

		if (qs == null || qs.isStartable()) {
			if (targetId == 204339) {
				if (dialogActionId == QUEST_SELECT) {
					return sendQuestDialog(env, 4762);
				} else {
					return sendQuestStartDialog(env);
				}
			}
		} else if (qs.getStatus() == QuestStatus.START) {
			int var = qs.getQuestVarById(0);
			if (targetId == 204339 && var == 0) {
				if (dialogActionId == QUEST_SELECT) {
					return sendQuestDialog(env, 1003);
				} else if (dialogActionId == SELECT1_1) {
					return sendQuestDialog(env, 1012);
				} else if (dialogActionId == SELECT1_2) {
					return sendQuestDialog(env, 1097);
				} else if (dialogActionId == SETPRO10) {
					return defaultCloseDialog(env, 0, 10, 182204147, 1);
				} else if (dialogActionId == SETPRO20) {
					return defaultCloseDialog(env, 0, 20, 182204147, 1);
				}
			} else if (targetId == 798080 && var == 10) {
				if (dialogActionId == QUEST_SELECT)
					return sendQuestDialog(env, 1352);
				else if (dialogActionId == SELECT_QUEST_REWARD)
					return handOver(env, 0);
			} else if (targetId == 798079 && var == 20) {
				if (dialogActionId == QUEST_SELECT)
					return sendQuestDialog(env, 1693);
				else if (dialogActionId == SELECT_QUEST_REWARD)
					return handOver(env, 1);
			}
		} else if (qs.getStatus() == QuestStatus.REWARD) {
			if (targetId == 798080 && qs.getQuestVarById(0) == 10 || targetId == 798079 && qs.getQuestVarById(0) == 20)
				return sendQuestEndDialog(env);
		}
		return false;
	}

	private boolean handOver(QuestEnv env, int rewardGroup) {
		QuestState qs = env.getPlayer().getQuestStateList().getQuestState(questId);
		removeQuestItem(env, 182204147, 1);
		qs.chooseReward(rewardGroup);
		qs.setStatus(QuestStatus.REWARD);
		updateQuestStatus(env);
		return sendQuestEndDialog(env);
	}
}
