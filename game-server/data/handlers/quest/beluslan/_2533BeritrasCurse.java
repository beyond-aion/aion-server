package quest.beluslan;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.model.gameobjects.Item;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.handlers.HandlerResult;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.services.QuestService;
import com.aionemu.gameserver.world.WorldMapType;

/**
 * @author Ritsu
 */
public class _2533BeritrasCurse extends AbstractQuestHandler {

	public _2533BeritrasCurse() {
		super(2533);
	}

	@Override
	public void register() {
		qe.registerQuestNpc(204801).addOnQuestStart(questId); // Gigrite
		qe.registerQuestNpc(204801).addOnTalkEvent(questId);
		qe.registerQuestItem(182204425, questId);// Empty Durable Potion Bottle
		qe.registerOnQuestTimerEnd(questId);
		qe.registerOnDie(questId);
		qe.registerOnEnterWorld(questId);
	}

	@Override
	public HandlerResult onItemUseEvent(final QuestEnv env, Item item) {

		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs != null && qs.getStatus() == QuestStatus.START) {
			if (player.isInsideZone("BERITRAS_WEAPON_220040000")) {
				if (qs.getQuestVarById(0) != 0 || !QuestService.questTimerStart(env, 300))
					return HandlerResult.FAILED;
				return HandlerResult.fromBoolean(useQuestItem(env, item, 0, 1, false, 182204426, 1, 0));
			}
		}
		return HandlerResult.SUCCESS; // ??
	}

	@Override
	public boolean onDialogEvent(QuestEnv env) {
		final Player player = env.getPlayer();
		int targetId = 0;
		if (env.getVisibleObject() instanceof Npc)
			targetId = ((Npc) env.getVisibleObject()).getNpcId();
		final QuestState qs = player.getQuestStateList().getQuestState(questId);
		int dialogActionId = env.getDialogActionId();

		if (qs == null || qs.isStartable()) {
			if (targetId == 204801) {
				if (dialogActionId == QUEST_SELECT)
					return sendQuestDialog(env, 4762);
				return sendQuestStartDialog(env, 182204425, 1);
			}
		} else if (qs.getStatus() == QuestStatus.START) {
			int var = qs.getQuestVarById(0);
			if (targetId == 204801) {
				switch (dialogActionId) {
					case QUEST_SELECT:
						return var == 1 && sendQuestDialog(env, 1352);
					case SELECT_QUEST_REWARD:
						if (var != 1)
							return false;
						QuestService.questTimerEnd(env);
						removeQuestItem(env, 182204426, 1);
						return defaultCloseDialog(env, 1, 1, true, true);
				}
			}
		} else if (qs.getStatus() == QuestStatus.REWARD) {
			if (targetId == 204801) {
				return sendQuestEndDialog(env);
			}
		}
		return false;
	}

	@Override
	public boolean onQuestTimerEndEvent(QuestEnv env) {
		return spoilPotion(env);
	}

	@Override
	public boolean onDieEvent(QuestEnv env) {
		return spoilPotion(env);
	}

	@Override
	public boolean onEnterWorldEvent(QuestEnv env) {
		Player player = env.getPlayer();
		// the timer doesn't survive a logout, teleports within Beluslan are fine
		if (player.getWorldId() == WorldMapType.BELUSLAN.getId() && player.getController().getQuestTimers().isRunning(questId))
			return false;
		return spoilPotion(env);
	}

	private boolean spoilPotion(QuestEnv env) {
		QuestState qs = env.getPlayer().getQuestStateList().getQuestState(questId);
		if (qs == null || qs.getStatus() != QuestStatus.START || qs.getQuestVarById(0) != 1)
			return false;
		QuestService.questTimerEnd(env);
		qs.setQuestVar(0);
		updateQuestStatus(env);
		removeQuestItem(env, 182204426, 1);
		giveQuestItem(env, 182204425, 1);
		return true;
	}
}
