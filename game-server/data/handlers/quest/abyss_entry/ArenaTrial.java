package quest.abyss_entry;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.services.QuestService;

public abstract class ArenaTrial extends AbstractQuestHandler {

	private static final int SUCCESS = 0x0A000005;
	private static final int RETRY = 0x0A000006;

	protected ArenaTrial(int questId) {
		super(questId);
	}

	protected abstract void enterArena(QuestEnv env);

	protected boolean arenaDialog(QuestEnv env, QuestState qs) {
		int progress = qs.getQuestVars().getQuestVars();
		switch (env.getDialogActionId()) {
			case USE_OBJECT:
			case QUEST_SELECT:
				if (progress == 4)
					return sendQuestDialog(env, 1693);
				if (progress == SUCCESS)
					return sendQuestDialog(env, 2034);
				if (progress == RETRY || progress == 6) // Older saves only stored the step on failure.
					return sendQuestDialog(env, 1779);
				return false;
			case SETPRO3:
				if (progress != 4 && progress != RETRY && progress != 6)
					return false;
				enterArena(env);
				qs.setTemporaryQuestVar(5);
				updateQuestStatus(env);
				return closeDialogWindow(env);
			case SETPRO4:
				if (progress != SUCCESS)
					return false;
				qs.setQuestVarById(0, 7);
				qs.setStatus(QuestStatus.REWARD);
				updateQuestStatus(env);
				return defaultCloseDialog(env, 7, 7);
		}
		return false;
	}

	protected boolean recordHuntKill(QuestEnv env, QuestState qs, int counter) {
		if (qs == null || qs.getStatus() != QuestStatus.START || qs.getQuestVarById(0) != 2 || qs.getQuestVarById(counter) >= 3)
			return false;
		qs.setQuestVarById(counter, qs.getQuestVarById(counter) + 1);
		updateQuestStatus(env);
		return true;
	}

	protected boolean recordArenaKill(QuestEnv env, QuestState qs, int movieId) {
		if (!inProgress(qs))
			return false;
		int kills = qs.getQuestVarById(4) + 1;
		if (kills < 10)
			qs.setTemporaryQuestVarById(4, kills);
		else
			qs.setQuestVar(SUCCESS);
		updateQuestStatus(env);
		if (kills == 10) {
			QuestService.questTimerEnd(env);
			playQuestMovie(env, movieId);
		}
		return true;
	}

	private boolean inProgress(QuestState qs) {
		return qs != null && qs.getStatus() == QuestStatus.START && qs.getQuestVarById(0) == 5 && qs.getQuestVarById(4) < 10;
	}

	protected boolean startArena(QuestEnv env, int worldId, int movieId) {
		if (env.getPlayer().getWorldId() != worldId)
			return failArena(env);
		QuestState qs = env.getPlayer().getQuestStateList().getQuestState(questId);
		if (!inProgress(qs) || qs.getQuestVars().getQuestVars() != 5)
			return false;
		playQuestMovie(env, movieId);
		return true;
	}

	protected boolean handleArenaMovie(QuestEnv env, int worldId, int movieId, int intro, int outro) {
		QuestState qs = env.getPlayer().getQuestStateList().getQuestState(questId);
		if (qs == null || qs.getStatus() != QuestStatus.START || env.getPlayer().getWorldId() != worldId)
			return false;
		if (movieId == intro && qs.getQuestVars().getQuestVars() == 5 && !QuestService.questTimerStart(env, 240))
			onQuestTimerEndEvent(env);
		return movieId == outro && qs.getQuestVarById(0) == 5 && qs.getQuestVarById(4) >= 10;
	}

	protected boolean failArena(QuestEnv env) {
		QuestState qs = env.getPlayer().getQuestStateList().getQuestState(questId);
		if (!inProgress(qs))
			return false;
		QuestService.questTimerEnd(env);
		qs.setQuestVar(RETRY);
		updateQuestStatus(env);
		return true;
	}
}
