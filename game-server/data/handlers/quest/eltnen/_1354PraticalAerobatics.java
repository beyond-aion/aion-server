package quest.eltnen;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.services.QuestService;
import com.aionemu.gameserver.skillengine.SkillEngine;

/**
 * @author Ritsu, Pad
 */
public class _1354PraticalAerobatics extends AbstractQuestHandler {

	// chronological order of the flight rings has been changed
	private String[] rings = { "ERACUS_TEMPLE_210020000_1", "ERACUS_TEMPLE_210020000_4", "ERACUS_TEMPLE_210020000_3", "ERACUS_TEMPLE_210020000_6",
		"ERACUS_TEMPLE_210020000_5", "ERACUS_TEMPLE_210020000_2", "ERACUS_TEMPLE_210020000_7" };

	private static final int STEP_FINISHED = 8;

	public _1354PraticalAerobatics() {
		super(1354);
	}

	@Override
	public void register() {
		qe.registerQuestNpc(203983).addOnQuestStart(questId);
		qe.registerQuestNpc(203983).addOnTalkEvent(questId);
		qe.registerOnQuestTimerEnd(questId);
		qe.registerOnDie(questId);
		qe.registerOnLogin(questId);
		for (String ring : rings) {
			qe.registerOnPassFlyingRings(ring, questId);
		}
	}

	@Override
	public boolean onPassFlyingRingEvent(QuestEnv env, String flyingRing) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs == null || qs.getStatus() != QuestStatus.START)
			return false;
		int step = qs.getQuestVarById(0);
		if (step < 1 || step > rings.length || !rings[step - 1].equals(flyingRing))
			return false;
		changeQuestStep(env, step, step + 1);
		SkillEngine.getInstance().applyEffectDirectly(260, player, player); // Wings of Aether
		if (step == rings.length)
			QuestService.questTimerEnd(env);
		return true;
	}

	@Override
	public boolean onDieEvent(QuestEnv env) {
		return restartRace(env);
	}

	@Override
	public void onLoginEvent(QuestEnv env) {
		restartRace(env);
	}

	private boolean restartRace(QuestEnv env) {
		QuestState qs = env.getPlayer().getQuestStateList().getQuestState(questId);
		if (qs == null || qs.getStatus() != QuestStatus.START)
			return false;
		int step = qs.getQuestVarById(0);
		if (step == 0 || step == STEP_FINISHED)
			return false;
		QuestService.questTimerEnd(env);
		return changeQuestStep(env, step, 0);
	}

	@Override
	public boolean onQuestTimerEndEvent(QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs == null || qs.getStatus() != QuestStatus.START)
			return false;

		qs.setQuestVarById(0, 10);
		updateQuestStatus(env);
		return true;
	}

	@Override
	public boolean onDialogEvent(QuestEnv env) {
		final Player player = env.getPlayer();
		int targetId = 0;
		int dialogActionId = env.getDialogActionId();
		if (env.getVisibleObject() instanceof Npc)
			targetId = ((Npc) env.getVisibleObject()).getNpcId();
		QuestState qs = player.getQuestStateList().getQuestState(questId);

		if (qs == null || qs.isStartable()) {
			if (targetId == 203983) {
				if (dialogActionId == QUEST_SELECT)
					return sendQuestDialog(env, 1011);
				else
					return sendQuestStartDialog(env);
			}
		} else if (qs.getStatus() == QuestStatus.START) {
			if (targetId == 203983) {
				int var0 = qs.getQuestVarById(0);
				switch (dialogActionId) {
					case QUEST_SELECT:
						if (var0 == 0)
							return sendQuestDialog(env, 1003);
						else if (var0 == 1)
							return sendQuestDialog(env, 2717);
						else if (var0 == STEP_FINISHED)
							return sendQuestDialog(env, 2375);
						else if (var0 == 10)
							return sendQuestDialog(env, 2716);
						return false;
					case SETPRO1:
						if (var0 != 0)
							return false;
						if (!QuestService.questTimerStart(env, 120))
							return closeDialogWindow(env);
						return defaultCloseDialog(env, 0, 1);
					case SETPRO2:
						if (var0 != 10)
							return false;
						qs.setQuestVarById(0, 0);
						updateQuestStatus(env);
						return closeDialogWindow(env);
					case SELECT_QUEST_REWARD:
						return defaultCloseDialog(env, STEP_FINISHED, STEP_FINISHED, true, true);
					case FINISH_DIALOG:
						return closeDialogWindow(env);
				}
			}
		} else if (qs.getStatus() == QuestStatus.REWARD) {
			if (targetId == 203983)
				return dialogActionId == USE_OBJECT ? sendQuestDialog(env, 2375) : sendQuestEndDialog(env);
		}
		return false;
	}
}
