package quest.eltnen;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.model.gameobjects.Item;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.serverpackets.SM_QUEST_ACTION.AbandonReason;
import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.handlers.HandlerResult;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.services.QuestService;

/**
 * @author Ritsu
 */
public class _1373WaterTherapy extends AbstractQuestHandler {

	public _1373WaterTherapy() {
		super(1373);
	}

	@Override
	public void register() {
		qe.registerQuestNpc(203949).addOnQuestStart(questId); // Aerope
		qe.registerQuestNpc(203949).addOnTalkEvent(questId);
		qe.registerQuestItem(182201372, questId);
		qe.registerOnQuestTimerEnd(questId);
		qe.registerOnEnterWorld(questId);
	}

	@Override
	public HandlerResult onItemUseEvent(final QuestEnv env, Item item) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs == null || qs.getStatus() != QuestStatus.START || qs.getQuestVarById(0) != 0 || !player.isInsideItemUseZone("LF2_ITEMUSEAREA_Q1373"))
			return HandlerResult.FAILED;
		if (!QuestService.questTimerStart(env, 180))
			return HandlerResult.FAILED;
		return HandlerResult.fromBoolean(useQuestItem(env, item, 0, 2, false, 182201373, 1, 0));
	}

	@Override
	public boolean onDialogEvent(QuestEnv env) {
		final Player player = env.getPlayer();
		int targetId = 0;
		int dialogActionId = env.getDialogActionId();
		if (env.getVisibleObject() instanceof Npc)
			targetId = ((Npc) env.getVisibleObject()).getNpcId();
		final QuestState qs = player.getQuestStateList().getQuestState(questId);

		if (qs == null || qs.isStartable()) {
			if (targetId == 203949) { // Aerope
				if (dialogActionId == QUEST_SELECT)
					return sendQuestDialog(env, 1011);
				return sendQuestStartDialog(env, 182201372, 1);
			}
		} else if (qs.getStatus() == QuestStatus.START) {
			switch (targetId) {
				case 203949:
					if (qs.getQuestVarById(0) == 2) {
						if (dialogActionId == QUEST_SELECT)
							return sendQuestDialog(env, 2375);
						else if (dialogActionId == CHECK_USER_HAS_QUEST_ITEM) {
							QuestService.questTimerEnd(env);
							checkQuestItems(env, 2, 2, true, 5, 2716);
							if (qs.getStatus() == QuestStatus.START)
								QuestService.abandonQuest(player, questId, AbandonReason.REMOVED_BY_QUEST);
							return true;
						} else
							return sendQuestEndDialog(env);
					}
			}
		} else if (qs.getStatus() == QuestStatus.REWARD) {
			if (targetId == 203949)
				return sendQuestEndDialog(env);
		}
		return false;
	}

	@Override
	public boolean onQuestTimerEndEvent(QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs != null && qs.getStatus() == QuestStatus.START) {
			removeQuestItem(env, 182201373, 1);
			QuestService.abandonQuest(player, questId, AbandonReason.REMOVED_BY_QUEST);
			return true;
		}
		return false;
	}

	@Override
	public boolean onEnterWorldEvent(QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		// the timer doesn't survive a logout, without this the time limit could be avoided by logging in again
		if (qs == null || qs.getStatus() != QuestStatus.START || qs.getQuestVarById(0) != 2
			|| player.getController().getQuestTimers().isRunning(questId))
			return false;
		return QuestService.abandonQuest(player, questId, AbandonReason.REMOVED_BY_QUEST);
	}
}
