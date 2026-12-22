package quest.ishalgen;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;

/**
 * @author vlog
 */
public class _2123TheImprisonedGourmet extends AbstractQuestHandler {

	public _2123TheImprisonedGourmet() {
		super(2123);
	}

	@Override
	public void register() {
		qe.registerQuestNpc(203550).addOnQuestStart(questId);
		qe.registerQuestNpc(203550).addOnTalkEvent(questId);
		qe.registerQuestNpc(700128).addOnTalkEvent(questId);
	}

	@Override
	public boolean onDialogEvent(final QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		int dialogActionId = env.getDialogActionId();
		int targetId = env.getTargetId();

		if (qs == null || qs.isStartable()) {
			if (targetId == 203550) { // Munin
				switch (dialogActionId) {
					case QUEST_SELECT:
						return sendQuestDialog(env, 1011);
					default: {
						return sendQuestStartDialog(env);
					}
				}
			}
		} else if (qs.getStatus() == QuestStatus.START) {
			switch (targetId) {
				case 203550: // Munin
					switch (dialogActionId) {
						case QUEST_SELECT:
							return sendQuestDialog(env, 1352);
						case SETPRO1:
							return handOver(env, 182203121, 1);
						case SETPRO2:
							return handOver(env, 182203122, 2);
						case SETPRO3:
							return handOver(env, 182203123, 3);
						case FINISH_DIALOG:
							return sendQuestSelectionDialog(env);
					}
					break;
				case 700128: // Methu Egg
					return true;
			}
		} else if (qs.getStatus() == QuestStatus.REWARD) {
			if (targetId == 203550) { // Munin
				return sendQuestEndDialog(env);
			}
		}
		return false;
	}

	private boolean handOver(QuestEnv env, int itemId, int choice) {
		Player player = env.getPlayer();
		if (player.getInventory().getItemCountByItemId(itemId) == 0)
			return sendQuestDialog(env, 1693);
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		qs.setQuestVar(choice);
		qs.chooseReward(choice - 1);
		qs.setStatus(QuestStatus.REWARD);
		updateQuestStatus(env);
		for (int questItemId : new int[] { 182203121, 182203122, 182203123 })
			removeQuestItem(env, questItemId, 1);
		return sendQuestDialog(env, choice + 4);
	}
}
