package com.aionemu.gameserver.questEngine.handlers.template;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.services.QuestService;

/** Choosing a side accepts the quest and determines both the hand-in NPC and the available follow-up quests. */
public class RewardChoice extends AbstractQuestHandler {

	private final int startNpc;
	private final int firstNpc;
	private final int secondNpc;

	public RewardChoice(int questId, int startNpc, int firstNpc, int secondNpc) {
		super(questId);
		this.startNpc = startNpc;
		this.firstNpc = firstNpc;
		this.secondNpc = secondNpc;
	}

	@Override
	public void register() {
		qe.registerQuestNpc(startNpc).addOnQuestStart(questId);
		qe.registerQuestNpc(startNpc).addOnTalkEvent(questId);
		qe.registerQuestNpc(firstNpc).addOnTalkEvent(questId);
		qe.registerQuestNpc(secondNpc).addOnTalkEvent(questId);
	}

	@Override
	public boolean onDialogEvent(QuestEnv env) {
		var quests = env.getPlayer().getQuestStateList();
		QuestState qs = quests.getQuestState(questId);
		int action = env.getDialogActionId();
		if (qs == null && env.getTargetId() == startNpc) {
			if (action == QUEST_SELECT)
				return sendQuestDialog(env, 4762);
			if ((action != SETPRO1 && action != SETPRO2) || !QuestService.startQuest(env))
				return false;
			qs = quests.getQuestState(questId);
			qs.chooseReward(action - SETPRO1);
			return defaultCloseDialog(env, 0, qs.getBranch(), true, false);
		}
		if (qs == null || qs.getStatus() != QuestStatus.REWARD)
			return false;
		int branch = qs.getBranch();
		if ((branch != 1 && branch != 2) || qs.getQuestVars().getQuestVars() != branch || env.getTargetId() != (branch == 1 ? firstNpc : secondNpc))
			return false;
		qs.setRewardGroup(branch - 1);
		return sendQuestEndDialog(env);
	}
}
