package quest.draupnir_cave;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;

public class _2677MakingASmallFlameWard extends AbstractQuestHandler {

	private static final int SVAFNIR = 204817;

	public _2677MakingASmallFlameWard() {
		super(2677);
	}

	@Override
	public void register() {
		qe.registerQuestNpc(SVAFNIR).addOnQuestStart(questId);
		qe.registerQuestNpc(SVAFNIR).addOnTalkEvent(questId);
	}

	@Override
	public boolean onDialogEvent(QuestEnv env) {
		if (env.getTargetId() != SVAFNIR)
			return false;
		QuestState qs = env.getPlayer().getQuestStateList().getQuestState(questId);
		int action = env.getDialogActionId();
		if (qs == null || qs.isStartable())
			return action == QUEST_SELECT ? sendQuestDialog(env, 4762) : sendQuestStartDialog(env);
		if (qs.getStatus() == QuestStatus.REWARD) {
			int branch = qs.getBranch();
			qs.setRewardGroup(branch >= 1 && branch <= 3 ? branch - 1 : 0);
			return sendQuestEndDialog(env);
		}
		if (qs.getStatus() != QuestStatus.START)
			return false;
		int step = qs.getQuestVarById(0);
		if (action == QUEST_SELECT)
			return sendQuestDialog(env, step == 0 ? 1011 : 1352);
		if (step == 0 && action == CHECK_USER_HAS_QUEST_ITEM)
			return checkQuestItems(env, 0, 1, false, 1352, 1097);
		if (step != 1)
			return false;
		int group = switch (action) {
			case SETPRO10 -> 0;
			case SETPRO20 -> 1;
			case SETPRO30 -> 2;
			default -> -1;
		};
		if (group < 0)
			return false;
		qs.chooseReward(group);
		changeQuestStep(env, 1, 1, true);
		return sendQuestDialog(env, 5 + group);
	}
}
