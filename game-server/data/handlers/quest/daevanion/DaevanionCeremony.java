package quest.daevanion;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;

abstract class DaevanionCeremony extends AbstractQuestHandler {

	protected DaevanionCeremony(int questId) {
		super(questId);
	}

	protected boolean onCeremonyDialog(QuestEnv env, QuestState qs, int movieId) {
		int step = qs.getQuestVarById(0);
		switch (env.getDialogActionId()) {
			case QUEST_SELECT:
				return switch (step) {
					case 1 -> sendQuestDialog(env, 2716);
					case 2 -> sendQuestDialog(env, 3057);
					case 3 -> sendQuestDialog(env, 3398);
					case 4 -> sendQuestDialog(env, 3739);
					default -> false;
				};
			case SETPRO2:
				return changeQuestStep(env, 1, 2) && sendQuestDialog(env, 3057);
			case SETPRO4:
			case SETPRO5:
				if (step != 2)
					return false;
				int branch = env.getDialogActionId() == SETPRO4 ? 1 : 2;
				qs.setBranch(branch);
				changeQuestStep(env, 2, branch + 2);
				return sendQuestSelectionDialog(env);
			case SELECT_QUEST_REWARD:
				if (step != 3 && step != 4)
					return false;
				var data = env.getPlayer().getCommonData();
				if (data.getDp() < 4000) {
					qs.setBranch(0);
					updateQuestStatus(env);
					return sendQuestDialog(env, step == 3 ? 3484 : 3825);
				}
				// A failed DP check cleared the choice. Both ceremonies pay the first reward group.
				qs.setBranch(step - 2);
				qs.setRewardGroup(0);
				data.addDp(-4000);
				changeQuestStep(env, step, step, true);
				playQuestMovie(env, movieId);
				return sendQuestDialog(env, 5);
		}
		return false;
	}
}
