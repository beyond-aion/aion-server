package quest;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.utils.PacketSendUtility;

public abstract class LoyaltyQuest extends AbstractQuestHandler {

	protected LoyaltyQuest(int questId) {
		super(questId);
	}

	protected boolean onRitualDialog(QuestEnv env, QuestState qs, int stoneId) {
		switch (env.getDialogActionId()) {
			case QUEST_SELECT:
				qs.setBranch(0);
				updateQuestStatus(env);
				return sendQuestDialog(env, 2716);
			case SELECT6_1:
			case SET_SUCCEED:
				var data = env.getPlayer().getCommonData();
				if (data.getDp() < 4000) {
					qs.setBranch((qs.getBranch() + 1) & 0xFF);
					updateQuestStatus(env);
					return sendQuestDialog(env, 2802);
				}
				if (qs.getBranch() != 1) {
					qs.setBranch(1);
					updateQuestStatus(env);
					return sendQuestDialog(env, 2717);
				}
				qs.setBranch(0);
				if (!removeQuestItem(env, stoneId, 1)) {
					updateQuestStatus(env);
					return sendQuestDialog(env, 2887);
				}
				data.addDp(-4000);
				boolean result = defaultCloseDialog(env, 5, 5, true, false);
				if (env.getVisibleObject() instanceof Npc npc)
					PacketSendUtility.sendMessage(env.getPlayer(), npc, questId == 3940 ? 1111103 : 1111124);
				return result;
			case FINISH_DIALOG:
				return closeDialogWindow(env);
		}
		return false;
	}
}
