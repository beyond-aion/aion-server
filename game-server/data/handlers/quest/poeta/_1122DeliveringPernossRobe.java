package quest.poeta;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;

/**
 * @author MrPoke
 */
public class _1122DeliveringPernossRobe extends AbstractQuestHandler {

	public _1122DeliveringPernossRobe() {
		super(1122);
	}

	@Override
	public void register() {
		qe.registerQuestNpc(203060).addOnQuestStart(questId);
		qe.registerQuestNpc(203060).addOnTalkEvent(questId);
		qe.registerQuestNpc(790001).addOnTalkEvent(questId);
	}

	@Override
	public boolean onDialogEvent(QuestEnv env) {
		final Player player = env.getPlayer();
		int targetId = 0;
		if (env.getVisibleObject() instanceof Npc)
			targetId = ((Npc) env.getVisibleObject()).getNpcId();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (targetId == 203060) {
			if (qs == null) {
				if (env.getDialogActionId() == QUEST_SELECT)
					return sendQuestDialog(env, 1011);
				return sendQuestStartDialog(env, 182200216, 1);
			}
		} else if (targetId == 790001) {
			if (qs != null && qs.getStatus() == QuestStatus.START) {
				switch (env.getDialogActionId()) {
					case QUEST_SELECT:
						return sendQuestDialog(env, 1352);
					case SETPRO1:
						return handOver(env, 182200218, 1, 1353);
					case SETPRO2:
						return handOver(env, 182200219, 2, 1438);
					case SETPRO3:
						return handOver(env, 182200220, 3, 1523);
					default:
						return sendQuestStartDialog(env);
				}
			} else if (qs != null && qs.getStatus() == QuestStatus.REWARD) {
				if (env.getDialogActionId() == USE_OBJECT) {
					switch (qs.getQuestVarById(0)) {
						case 1:
							return sendQuestDialog(env, 1353);
						case 2:
							return sendQuestDialog(env, 1438);
						case 3:
							return sendQuestDialog(env, 1523);
					}
				}
				return sendQuestEndDialog(env);
			}
		}
		return false;
	}

	private boolean handOver(QuestEnv env, int robeId, int choice, int page) {
		Player player = env.getPlayer();
		if (player.getInventory().getItemCountByItemId(robeId) == 0)
			return sendQuestDialog(env, 1608);
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		qs.setQuestVar(choice);
		qs.chooseReward(choice - 1);
		qs.setStatus(QuestStatus.REWARD);
		updateQuestStatus(env);
		for (int itemId : new int[] { 182200216, 182200218, 182200219, 182200220 })
			removeQuestItem(env, itemId, 1);
		return sendQuestDialog(env, page);
	}
}
