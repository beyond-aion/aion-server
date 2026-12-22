package quest.poeta;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.model.gameobjects.Item;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.serverpackets.SM_QUEST_ACTION.AbandonReason;
import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.handlers.HandlerResult;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.services.QuestService;
import com.aionemu.gameserver.utils.PacketSendUtility;

/**
 * Reading the diary offers the quest and turns it into the opened diary, which can be read again until it is given back to Namus.
 * 
 * @author Rhys2002, Birthright
 */
public class _1114TheNymphsGown extends AbstractQuestHandler {

	private static final int NAMUS = 203075, ASTEROS = 203058, SEIRENIA = 203175, SEIRENIAS_CLOTHES = 700008;
	private static final int DIARY = 182200214, OPENED_DIARY = 182200226, NYMPHS_DRESS = 182200217;

	public _1114TheNymphsGown() {
		super(1114);
	}

	@Override
	public void register() {
		qe.registerQuestItem(DIARY, questId);
		qe.registerQuestItem(OPENED_DIARY, questId);
		qe.registerQuestNpc(NAMUS).addOnTalkEvent(questId);
		qe.registerQuestNpc(ASTEROS).addOnTalkEvent(questId);
		qe.registerQuestNpc(SEIRENIAS_CLOTHES).addOnTalkEvent(questId);
	}

	@Override
	public HandlerResult onItemUseEvent(QuestEnv env, Item item) {
		QuestState qs = env.getPlayer().getQuestStateList().getQuestState(questId);
		if (qs != null && !qs.isStartable() || !QuestService.checkStartConditions(env.getPlayer(), questId, true))
			return HandlerResult.FAILED;
		sendQuestDialog(env, 4);
		if (item.getItemId() == DIARY) {
			removeQuestItem(env, DIARY, 1);
			giveQuestItem(env, OPENED_DIARY, 1);
		}
		return HandlerResult.SUCCESS;
	}

	@Override
	public void onAbandonEvent(QuestEnv env) {
		if (removeQuestItem(env, OPENED_DIARY, 1))
			giveQuestItem(env, DIARY, 1);
	}

	@Override
	public boolean onDialogEvent(QuestEnv env) {
		QuestState qs = env.getPlayer().getQuestStateList().getQuestState(questId);
		if (qs == null || qs.isStartable()) {
			if (env.getTargetId() != 0)
				return false;
			if (env.getDialogActionId() == QUEST_ACCEPT_1)
				QuestService.startQuest(env);
			return closeDialogWindow(env);
		}
		if (qs.getStatus() == QuestStatus.REWARD)
			return env.getTargetId() == (qs.getQuestVarById(0) == 4 ? NAMUS : ASTEROS) && sendQuestEndDialog(env);
		if (qs.getStatus() != QuestStatus.START)
			return false;
		return switch (env.getTargetId()) {
			case NAMUS -> onNamusDialog(env, qs);
			case ASTEROS -> onAsterosDialog(env, qs);
			case SEIRENIAS_CLOTHES -> onClothesTaken(env, qs);
			default -> false;
		};
	}

	private boolean onNamusDialog(QuestEnv env, QuestState qs) {
		int step = qs.getQuestVarById(0);
		switch (env.getDialogActionId()) {
			case QUEST_SELECT:
				if (step == 0) {
					if (env.getPlayer().getInventory().getItemCountByItemId(OPENED_DIARY) > 0)
						return sendQuestDialog(env, 1011);
					sendQuestDialog(env, 2716);
					return QuestService.abandonQuest(env.getPlayer(), questId, AbandonReason.REMOVED_BY_QUEST);
				} else if (step == 2) {
					return sendQuestDialog(env, 1693);
				} else if (step == 3) {
					return sendQuestDialog(env, 2375);
				}
				return false;
			case SETPRO1:
				if (step != 0)
					return false;
				removeQuestItem(env, DIARY, 1);
				removeQuestItem(env, OPENED_DIARY, 1);
				return defaultCloseDialog(env, 0, 1);
			case SETPRO2:
				return step == 2 && defaultCloseDialog(env, 2, 3);
			case SELECT_QUEST_REWARD:
				if (step != 2 && step != 3)
					return false;
				removeQuestItem(env, NYMPHS_DRESS, 1);
				qs.chooseReward(1);
				changeQuestStep(env, step, 4, true);
				return sendQuestEndDialog(env);
		}
		return false;
	}

	private boolean onAsterosDialog(QuestEnv env, QuestState qs) {
		if (qs.getQuestVarById(0) != 3)
			return false;
		switch (env.getDialogActionId()) {
			case QUEST_SELECT:
				return sendQuestDialog(env, 2034);
			case SETPRO2:
				return closeDialogWindow(env);
			case SETPRO3:
				removeQuestItem(env, NYMPHS_DRESS, 1);
				qs.chooseReward(0);
				changeQuestStep(env, 3, 3, true);
				return sendQuestDialog(env, 5);
		}
		return false;
	}

	private boolean onClothesTaken(QuestEnv env, QuestState qs) {
		if (env.getDialogActionId() != USE_OBJECT || qs.getQuestVarById(0) != 1)
			return false;
		Player player = env.getPlayer();
		giveQuestItem(env, NYMPHS_DRESS, 1);
		changeQuestStep(env, 1, 2);
		player.getKnownList().forEachNpc(npc -> {
			if (npc.getNpcId() == SEIRENIA && !npc.isDead()) {
				PacketSendUtility.broadcastMessage(npc, 1100600);
				npc.getAggroList().addHate(player, 1);
			}
		});
		return true;
	}
}
