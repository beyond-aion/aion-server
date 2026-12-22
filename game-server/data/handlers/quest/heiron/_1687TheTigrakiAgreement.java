package quest.heiron;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;

/**
 * Go to Draupnir Cave in Asmodae and get Blue Balaur Blood (186000035) (2) and Balaur Rainbow Scales (186000036) (5) for Brosia (204601). Go to
 * Brosia to choose your reward.
 * 
 * @author Balthazar, vlog
 */
public class _1687TheTigrakiAgreement extends AbstractQuestHandler {

	public _1687TheTigrakiAgreement() {
		super(1687);
	}

	@Override
	public void register() {
		qe.registerQuestNpc(204601).addOnQuestStart(questId);
		qe.registerQuestNpc(204601).addOnTalkEvent(questId);
	}

	@Override
	public boolean onDialogEvent(QuestEnv env) {
		final Player player = env.getPlayer();
		final QuestState qs = player.getQuestStateList().getQuestState(questId);

		int targetId = 0;
		if (env.getVisibleObject() instanceof Npc)
			targetId = ((Npc) env.getVisibleObject()).getNpcId();

		if (qs == null || qs.isStartable()) {
			if (targetId == 204601) { // Brosia
				if (env.getDialogActionId() == QUEST_SELECT)
					return sendQuestDialog(env, 4762);
				else
					return sendQuestStartDialog(env);
			}
		} else if (qs.getStatus() == QuestStatus.START) {
			int var = qs.getQuestVarById(0);
			if (targetId == 204601) { // Brosia
				switch (env.getDialogActionId()) {
					case QUEST_SELECT:
						return sendQuestDialog(env, var == 0 ? 1011 : 1352);
					case CHECK_USER_HAS_QUEST_ITEM:
						return checkQuestItems(env, 0, 1, false, 1352, 1097);
					case FINISH_DIALOG:
						return defaultCloseDialog(env, var, var);
					case SETPRO10:
						if (var != 1)
							return false;
						qs.chooseReward(0);
						changeQuestStep(env, 1, 1, true);
						return sendQuestDialog(env, 5); // reward 1
					case SETPRO20:
						if (var != 1)
							return false;
						qs.chooseReward(1);
						changeQuestStep(env, 1, 1, true);
						return sendQuestDialog(env, 6); // reward 2
					case SETPRO30:
						if (var != 1)
							return false;
						qs.chooseReward(2);
						changeQuestStep(env, 1, 1, true);
						return sendQuestDialog(env, 7); // reward 3
				}
			}
		} else if (qs.getStatus() == QuestStatus.REWARD) {
			if (targetId == 204601) { // Brosia
				return sendQuestEndDialog(env);
			}
		}
		return false;
	}
}
