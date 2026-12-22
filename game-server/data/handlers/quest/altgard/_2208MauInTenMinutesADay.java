package quest.altgard;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.model.gameobjects.Item;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.handlers.HandlerResult;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;

/**
 * @author Mr. Poke
 */
public class _2208MauInTenMinutesADay extends AbstractQuestHandler {

	public _2208MauInTenMinutesADay() {
		super(2208);
	}

	@Override
	public void register() {
		qe.registerQuestNpc(203591).addOnQuestStart(questId);
		qe.registerQuestNpc(203591).addOnTalkEvent(questId);
		qe.registerQuestNpc(203589).addOnTalkEvent(questId);
		qe.registerQuestItem(182203205, questId);
	}

	@Override
	public boolean onDialogEvent(QuestEnv env) {
		final Player player = env.getPlayer();
		int targetId = 0;
		if (env.getVisibleObject() instanceof Npc)
			targetId = ((Npc) env.getVisibleObject()).getNpcId();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs == null || qs.isStartable()) {
			if (targetId == 203591) {
				if (env.getDialogActionId() == QUEST_SELECT)
					return sendQuestDialog(env, 1011);
				return sendQuestStartDialog(env, 182203205, 1);
			}
		} else if (qs.getStatus() == QuestStatus.START) {
			if (targetId == 203589) {
				int var = qs.getQuestVarById(0);
				if (env.getDialogActionId() == QUEST_SELECT) {
					if (var == 0)
						return sendQuestDialog(env, 1693);
					else if (var == 1)
						return sendQuestDialog(env, 1352);
				} else if (env.getDialogActionId() == SETPRO1) {
					return defaultCloseDialog(env, 1, 1, true, false);
				} else if (env.getDialogActionId() == FINISH_DIALOG) {
					return closeDialogWindow(env);
				}
			}
		} else if (qs.getStatus() == QuestStatus.REWARD) {
			if (targetId == 203591) {
				if (env.getDialogActionId() == USE_OBJECT || env.getDialogActionId() == QUEST_SELECT)
					return sendQuestDialog(env, 2375);
				return sendQuestEndDialog(env);
			}
		}
		return false;
	}

	@Override
	public HandlerResult onItemUseEvent(final QuestEnv env, Item item) {
		final Player player = env.getPlayer();
		final int id = item.getItemTemplate().getTemplateId();
		final int itemObjId = item.getObjectId();

		if (id != 182203205)
			return HandlerResult.UNKNOWN;
		final QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs == null || qs.getStatus() != QuestStatus.START || qs.getQuestVarById(0) != 0)
			return HandlerResult.FAILED;
		player.getInventory().decreaseByObjectId(itemObjId, 1);
		qs.setQuestVarById(0, 1);
		updateQuestStatus(env);
		return HandlerResult.SUCCESS;
	}
}
