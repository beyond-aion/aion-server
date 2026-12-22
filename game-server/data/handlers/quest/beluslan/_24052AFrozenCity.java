package quest.beluslan;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.model.gameobjects.Item;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.handlers.HandlerResult;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.services.QuestService;

/**
 * @author Ritsu, Majka
 */
public class _24052AFrozenCity extends AbstractQuestHandler {

	public _24052AFrozenCity() {
		super(24052);
	}

	@Override
	public void register() {
		int[] npc_ids = { 204753, 790016, 730036, 279000 };
		qe.registerQuestItem(182215378, questId);
		qe.registerQuestItem(182215379, questId);
		qe.registerQuestItem(182215380, questId);
		qe.registerOnQuestCompleted(questId);
		qe.registerOnLevelChanged(questId);
		qe.registerOnLogin(questId);
		qe.registerOnQuestTimerEnd(questId);
		qe.registerQuestNpc(233864).addOnKillEvent(questId);
		for (int npc_id : npc_ids)
			qe.registerQuestNpc(npc_id).addOnTalkEvent(questId);
	}

	@Override
	public void onQuestCompletedEvent(QuestEnv env) {
		defaultOnQuestCompletedEvent(env, 24050);
	}

	@Override
	public void onLevelChangedEvent(Player player) {
		defaultOnLevelChangedEvent(player, 24050);
	}

	@Override
	public boolean onDialogEvent(QuestEnv env) {
		final Player player = env.getPlayer();
		final QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs == null)
			return false;

		int var = qs.getQuestVarById(0);
		int targetId = env.getTargetId();
		int dialogActionId = env.getDialogActionId();

		if (qs.getStatus() == QuestStatus.REWARD) {
			if (targetId == 204753) {
				if (dialogActionId == USE_OBJECT) {
					return sendQuestDialog(env, 10002);
				}
				int[] questItems = { 182215378, 182215379, 182215380 };
				return sendQuestEndDialog(env, questItems);
			}
		} else if (qs.getStatus() != QuestStatus.START) {
			return false;
		}
		if (targetId == 204753) {
			switch (dialogActionId) {
				case QUEST_SELECT:
					if (var == 0)
						return sendQuestDialog(env, 1011);
					return false;
				case SELECT1_1:
					playQuestMovie(env, 242);
					break;
				case SELECT1_2:
					return var == 0 && sendQuestDialog(env, 1097);
				case SETPRO1:
					if (var != 0)
						return false;
					giveQuestItem(env, 182215378, 1);
					giveQuestItem(env, 182215379, 1);
					giveQuestItem(env, 182215380, 1);
					qs.setTemporaryQuestVar(1);
					updateQuestStatus(env);
					return closeDialogWindow(env);
			}
		}
		return false;
	}

	@Override
	public HandlerResult onItemUseEvent(final QuestEnv env, Item item) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs == null || qs.getStatus() != QuestStatus.START)
			return HandlerResult.UNKNOWN;
		if (!player.isInsideItemUseZone("DF3_ITEMUSEAREA_Q2056"))
			return HandlerResult.FAILED;

		int var = qs.getQuestVarById(0);
		int movieId;
		if (item.getItemId() == 182215378 && var == 1)
			movieId = 243;
		else if (item.getItemId() == 182215379 && var == 2)
			movieId = 244;
		else if (item.getItemId() == 182215380 && var == 3 && QuestService.questTimerStart(env, 300))
			movieId = 245;
		else
			return HandlerResult.FAILED;

		removeQuestItem(env, item.getItemId(), 1);
		playQuestMovie(env, movieId);
		qs.setTemporaryQuestVar(var + 1);
		updateQuestStatus(env);
		if (var == 3)
			spawnNearby(233864, player, 5);
		return HandlerResult.SUCCESS;
	}

	@Override
	public boolean onKillEvent(QuestEnv env) {
		QuestState qs = env.getPlayer().getQuestStateList().getQuestState(questId);
		if (qs != null && qs.getStatus() == QuestStatus.START && qs.getQuestVarById(0) == 4)
			finishFight(env);
		forParty(env, 4, this::finishFight);
		return true;
	}

	private void finishFight(QuestEnv env) {
		QuestService.questTimerEnd(env);
		changeQuestStep(env, 4, 4, true);
	}

	@Override
	public boolean onQuestTimerEndEvent(QuestEnv env) {
		return resetProgress(env);
	}

	@Override
	public void onLoginEvent(QuestEnv env) {
		resetProgress(env); // older saves can hold a step in between, but the essences for it are no longer handed out one by one
	}

	private boolean resetProgress(QuestEnv env) {
		QuestState qs = env.getPlayer().getQuestStateList().getQuestState(questId);
		if (qs == null || qs.getStatus() != QuestStatus.START || qs.getQuestVarById(0) == 0)
			return false;
		qs.setQuestVar(0);
		updateQuestStatus(env);
		return true;
	}
}
