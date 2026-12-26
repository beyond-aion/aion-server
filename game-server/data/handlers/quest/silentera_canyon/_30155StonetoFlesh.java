package quest.silentera_canyon;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;

/**
 * @author Ritsu
 */
public class _30155StonetoFlesh extends AbstractQuestHandler {

	public _30155StonetoFlesh() {
		super(30155);
	}

	@Override
	public void register() {
		qe.registerQuestNpc(799234).addOnQuestStart(questId);
		qe.registerQuestNpc(799234).addOnTalkEvent(questId);
		qe.registerQuestNpc(204433).addOnTalkEvent(questId);
		qe.registerQuestNpc(204304).addOnTalkEvent(questId);
	}

	@Override
	public boolean onDialogEvent(QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		int dialogActionId = env.getDialogActionId();

		int targetId = env.getTargetId();

		if (qs == null || qs.isStartable()) {
			if (targetId == 799234) {
				if (dialogActionId == QUEST_SELECT) {
					return sendQuestDialog(env, 1011);
				} else
					return sendQuestStartDialog(env);
			}
			return false;
		}

		if (targetId == 204433 && qs.getStatus() == QuestStatus.START && qs.getQuestVarById(0) == 0) {
			if (dialogActionId == QUEST_SELECT)
				return sendQuestDialog(env, 1352);
			if (dialogActionId == SETPRO1)
				return defaultCloseDialog(env, 0, 1, 182209252, 1);
		}
		if (targetId != 799234 && targetId != 204304)
			return false;

		boolean nep = targetId == 799234;
		int step = nep ? 2 : 3;
		int page = nep ? 2375 : 2716;
		if (qs.getStatus() == QuestStatus.START) {
			int var = qs.getQuestVarById(0);
			if (var == 1) {
				if (dialogActionId == QUEST_SELECT || dialogActionId == USE_OBJECT)
					return sendQuestDialog(env, nep ? 1693 : 2034);
				if (dialogActionId != (nep ? SETPRO2 : SETPRO3))
					return false;
			} else if (var != step) {
				return false;
			} else if (dialogActionId != SELECT_QUEST_REWARD && dialogActionId != QUEST_SELECT && dialogActionId != USE_OBJECT) {
				return false;
			}
			// Older saves can still be on step 2 or 3 before entering the reward state.
			qs.chooseReward(nep ? 0 : 1);
			qs.setQuestVar(step);
			qs.setStatus(QuestStatus.REWARD);
			updateQuestStatus(env);
			if (dialogActionId != SELECT_QUEST_REWARD)
				return sendQuestDialog(env, page);
		}
		if (qs.getStatus() != QuestStatus.REWARD || qs.getBranch() != step - 1)
			return false;
		if (dialogActionId == USE_OBJECT || dialogActionId == QUEST_SELECT)
			return sendQuestDialog(env, page);
		return sendQuestEndDialog(env);
	}
}
