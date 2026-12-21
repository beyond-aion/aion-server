package quest.reshanta;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.model.TaskId;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.handlers.QuestMovie;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.utils.PacketSendUtility;

/**
 * @author Artur, Majka
 */
public class _14042ARescueOperation extends AbstractQuestHandler {

	private final static int[] npcs = { 278502, 278517, 278590, 253623 };
	private final static int ESCORT_STEP = 4;
	private final static int ROLLBACK_STEP = 3;
	private final static int SUCCESS_MOVIE = 270;

	public _14042ARescueOperation() {
		super(14042);
	}

	@Override
	public void register() {
		qe.registerOnQuestCompleted(questId);
		qe.registerOnLevelChanged(questId);
		for (int npc : npcs) {
			qe.registerQuestNpc(npc).addOnTalkEvent(questId);
		}
		qe.registerOnLogOut(questId);
		qe.registerOnDie(questId);
		qe.registerOnLogin(questId);
		qe.registerAddOnReachTargetEvent(questId);
		qe.registerAddOnLostTargetEvent(questId);
	}

	@Override
	public boolean onDialogEvent(QuestEnv env) {
		final Player player = env.getPlayer();
		final QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs == null)
			return false;
		int var = qs.getQuestVarById(0);
		int targetId = 0;
		if (env.getVisibleObject() instanceof Npc)
			targetId = ((Npc) env.getVisibleObject()).getNpcId();

		if (qs.getStatus() == QuestStatus.START) {
			switch (targetId) {
				case 278502: // Sakmis
					switch (env.getDialogActionId()) {
						case QUEST_SELECT:
							if (var == 0)
								return sendQuestDialog(env, 1011);
							return false;
						case SETPRO1:
							return defaultCloseDialog(env, 0, 1); // 1
					}
					break;
				case 278517: // Nereus
					switch (env.getDialogActionId()) {
						case QUEST_SELECT:
							if (var == 1)
								return sendQuestDialog(env, 1352);
							return false;
						case SETPRO2:
							return defaultCloseDialog(env, 1, 2); // 2
					}
					break;
				case 278590: // Dactyl
					switch (env.getDialogActionId()) {
						case QUEST_SELECT:
							if (var == 2)
								return sendQuestDialog(env, 1693);
							return false;
						case SETPRO3:
							return defaultCloseDialog(env, 2, 3); // 3
					}
					break;
				case 253623: // Captured Elyos Prisoner
					switch (env.getDialogActionId()) {
						case QUEST_SELECT:
							if (var == 3)
								return sendQuestDialog(env, 2034);
							return false;
						case SELECT4_1:
							if (var != 3)
								return false;
							QuestMovie.playWithGroup(env, 269);
							return sendQuestDialog(env, 2035);
						case SETPRO4:
							if (var != 3)
								return false;
							Npc prisoner = (Npc) env.getVisibleObject();
							closeDialogWindow(env);
							if (!prisoner.getController().claimQuestOwner(player.getObjectId()))
								return true;
							prisoner.getController().disableTalk();
							if (!defaultStartFollowEvent(env, prisoner, 1295.1139f, 1498.6543f, 1571.1763f, 0, 0)) {
								prisoner.getController().enableTalk();
								prisoner.getController().releaseQuestOwner(player.getObjectId());
								return false;
							}
							qs.setTemporaryQuestVar(ESCORT_STEP);
							updateQuestStatus(env);
							PacketSendUtility.sendMessage(player, prisoner, 1100680);
							startEscortTimer(env, prisoner, 15000, 30f, ESCORT_STEP, ROLLBACK_STEP, new int[] { 30000, 105000 },
								new int[] { 1100686, 1100692 });
							return true;
					}
					break;
			}
		} else if (qs.getStatus() == QuestStatus.REWARD) {
			if (targetId == 278517) { // Nereus
				if (env.getDialogActionId() == USE_OBJECT)
					return sendQuestDialog(env, 10002);
				return sendQuestEndDialog(env);
			}
		}
		return false;
	}

	@Override
	public boolean onLogOutEvent(QuestEnv env) {
		return rollbackFollowProgress(env, ESCORT_STEP, ROLLBACK_STEP);
	}

	@Override
	public boolean onDieEvent(QuestEnv env) {
		return rollbackFollowProgress(env, ESCORT_STEP, ROLLBACK_STEP);
	}

	@Override
	public void onLoginEvent(QuestEnv env) {
		rollbackFollowProgress(env, ESCORT_STEP, ROLLBACK_STEP);
	}

	@Override
	public boolean onNpcReachTargetEvent(QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs == null || qs.getStatus() != QuestStatus.START || qs.getQuestVarById(0) != ESCORT_STEP)
			return false;
		if (env.getVisibleObject() instanceof Npc prisoner) {
			if (prisoner.getController().getQuestOwnerId() != player.getObjectId())
				return false;
			prisoner.getController().cancelTask(TaskId.QUEST_ESCORT);
		}
		return shareFollowSuccess(env, ROLLBACK_STEP, ESCORT_STEP, SUCCESS_MOVIE);
	}

	@Override
	public boolean onNpcLostTargetEvent(QuestEnv env) {
		Player player = env.getPlayer();
		boolean prisonerDead = false;
		if (env.getVisibleObject() instanceof Npc prisoner) {
			prisoner.getController().cancelTask(TaskId.QUEST_ESCORT);
			prisonerDead = prisoner.isDead();
		}
		boolean rolledBack = rollbackFollowProgress(env, ESCORT_STEP, ROLLBACK_STEP);
		if (rolledBack && prisonerDead)
			PacketSendUtility.sendMessage(player, (Npc) env.getVisibleObject(), 1100699);
		return rolledBack;
	}

	@Override
	public void onQuestCompletedEvent(QuestEnv env) {
		defaultOnQuestCompletedEvent(env, 14040);
	}

	@Override
	public void onLevelChangedEvent(Player player) {
		defaultOnLevelChangedEvent(player, 14040);
	}
}
