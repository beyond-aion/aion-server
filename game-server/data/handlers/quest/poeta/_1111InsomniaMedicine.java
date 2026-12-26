package quest.poeta;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.serverpackets.SM_QUEST_ACTION.AbandonReason;
import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.services.QuestService;

/**
 * The remedy picked from Uno decides the reward, which Namus only hands out if the player still has that remedy.
 * 
 * @author MrPoke, Birthright
 */
public class _1111InsomniaMedicine extends AbstractQuestHandler {

	private static final int NAMUS = 203075, UNO = 203061;
	private static final int FIRST_REMEDY = 182200222, SECOND_REMEDY = 182200221;
	private static final int STEP_FIRST_REMEDY = 2, STEP_SECOND_REMEDY = 3, STEP_FIRST_DELIVERED = 20, STEP_SECOND_DELIVERED = 30;

	public _1111InsomniaMedicine() {
		super(1111);
	}

	@Override
	public void register() {
		qe.registerQuestNpc(NAMUS).addOnQuestStart(questId);
		qe.registerQuestNpc(NAMUS).addOnTalkEvent(questId);
		qe.registerQuestNpc(UNO).addOnTalkEvent(questId);
	}

	@Override
	public boolean onDialogEvent(QuestEnv env) {
		QuestState qs = env.getPlayer().getQuestStateList().getQuestState(questId);
		if (qs == null || qs.isStartable()) {
			if (env.getTargetId() != NAMUS)
				return false;
			return env.getDialogActionId() == QUEST_SELECT ? sendQuestDialog(env, 1011) : sendQuestStartDialog(env);
		}
		if (qs.getStatus() == QuestStatus.START && env.getTargetId() == UNO)
			return onUnoDialog(env, qs);
		if (qs.getStatus() == QuestStatus.REWARD && env.getTargetId() == NAMUS)
			return onNamusRewardDialog(env, qs);
		return false;
	}

	private boolean onUnoDialog(QuestEnv env, QuestState qs) {
		int step = qs.getQuestVarById(0);
		switch (env.getDialogActionId()) {
			case QUEST_SELECT:
				return switch (step) {
					case 0 -> sendQuestDialog(env, 1352);
					case 1 -> sendQuestDialog(env, 1353);
					case STEP_FIRST_REMEDY -> sendQuestDialog(env, 1354);
					case STEP_SECOND_REMEDY -> sendQuestDialog(env, 1375);
					default -> false;
				};
			case CHECK_USER_HAS_QUEST_ITEM:
				return checkQuestItems(env, 0, 1, false, 1353, 1693);
			case SELECT2_1_1:
				return step == 1 && changeQuestStep(env, 1, STEP_FIRST_REMEDY) && sendQuestDialog(env, 1354);
			case SELECT2_1_2:
				return step == 1 && changeQuestStep(env, 1, STEP_SECOND_REMEDY) && sendQuestDialog(env, 1375);
			case SETPRO1:
				return step == STEP_FIRST_REMEDY && defaultCloseDialog(env, step, step, true, false, FIRST_REMEDY, 1, 0, 0);
			case SETPRO2:
				return step == STEP_SECOND_REMEDY && defaultCloseDialog(env, step, step, true, false, SECOND_REMEDY, 1, 0, 0);
			case FINISH_DIALOG:
				return closeDialogWindow(env);
		}
		return false;
	}

	private boolean onNamusRewardDialog(QuestEnv env, QuestState qs) {
		Player player = env.getPlayer();
		int step = qs.getQuestVarById(0);
		if (env.getDialogActionId() == USE_OBJECT || env.getDialogActionId() == QUEST_SELECT) {
			if (step == STEP_FIRST_REMEDY || step == STEP_SECOND_REMEDY) {
				boolean isFirst = step == STEP_FIRST_REMEDY;
				if (!removeQuestItem(env, isFirst ? FIRST_REMEDY : SECOND_REMEDY, 1))
					return sendQuestDialog(env, 3057);
				changeQuestStep(env, step, isFirst ? STEP_FIRST_DELIVERED : STEP_SECOND_DELIVERED);
				return sendQuestDialog(env, isFirst ? 2375 : 2716);
			}
		} else if (env.getDialogActionId() == SETPRO3) {
			closeDialogWindow(env);
			return QuestService.abandonQuest(player, questId, AbandonReason.REMOVED_BY_QUEST);
		}
		if (step != STEP_FIRST_DELIVERED && step != STEP_SECOND_DELIVERED)
			return false;
		qs.setRewardGroup(step == STEP_FIRST_DELIVERED ? 0 : 1);
		return sendQuestEndDialog(env);
	}
}
