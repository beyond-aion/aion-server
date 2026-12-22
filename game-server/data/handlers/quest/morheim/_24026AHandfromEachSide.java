package quest.morheim;

import static com.aionemu.gameserver.model.DialogAction.*;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.aionemu.gameserver.model.animations.TeleportAnimation;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.services.QuestService;
import com.aionemu.gameserver.services.teleport.TeleportService;

/**
 * Talk with Aegir (204301). Meet Taisan (204403). Pass through Morheim Abyss Gate and talk with Kargate (204423). Protect Kargate from the Balaur:
 * <spawnpos: 254.21326, 256.9302, 226.6418, 93>. Draconute Scout (280818), Crusader (211624), Chandala Scaleguard (213578), Chandala Fangblade
 * (213579). Speak to Kargate. Report back to Aegir.
 * 
 * @author Ritsu, Pad
 */
public class _24026AHandfromEachSide extends AbstractQuestHandler {

	private final static int[] mobIds = { 213575, 280818 };
	private final Map<Integer, Integer> balaurKilled = new ConcurrentHashMap<>(); // by the object ID of the player defending Kargate

	public _24026AHandfromEachSide() {
		super(24026);
	}

	@Override
	public void register() {
		int[] npcIds = { 204301, 204403, 204432 };
		qe.registerOnQuestCompleted(questId);
		qe.registerOnLevelChanged(questId);
		qe.registerOnQuestTimerEnd(questId);
		qe.registerOnLogOut(questId);
		qe.registerOnEnterWorld(questId);
		for (int npcId : npcIds)
			qe.registerQuestNpc(npcId).addOnTalkEvent(questId);
		for (int mob : mobIds)
			qe.registerQuestNpc(mob).addOnKillEvent(questId);
	}

	@Override
	public void onQuestCompletedEvent(QuestEnv env) {
		int[] quests = { 24025, 24024, 24023, 24022, 24021, 24020 };
		defaultOnQuestCompletedEvent(env, quests);
	}

	@Override
	public void onLevelChangedEvent(Player player) {
		int[] quests = { 24025, 24024, 24023, 24022, 24021, 24020 };
		defaultOnLevelChangedEvent(player, quests);
	}

	@Override
	public boolean onDialogEvent(QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs == null)
			return false;
		int var = qs.getQuestVarById(0);
		int targetId = env.getTargetId();
		int dialogActionId = env.getDialogActionId();

		if (qs.getStatus() == QuestStatus.REWARD) {
			if (targetId == 204301) { // Aegir
				if (dialogActionId == USE_OBJECT)
					return sendQuestDialog(env, 2375);
				else
					return sendQuestEndDialog(env);
			}
		} else if (qs.getStatus() == QuestStatus.START) {
			switch (targetId) {
				case 204301: // Aegir
					switch (dialogActionId) {
						case QUEST_SELECT:
							if (var == 0)
								return sendQuestDialog(env, 1011);
							return false;
						case SETPRO1:
							if (var != 0)
								return false;
							TeleportService.teleportTo(player, 220020000, 2792, 480, 266.25f, (byte) 25, TeleportAnimation.FADE_OUT_BEAM);
							return defaultCloseDialog(env, 0, 1);
					}
					break;
				case 204403: // Taisan
					switch (dialogActionId) {
						case QUEST_SELECT:
							if (var == 1)
								return sendQuestDialog(env, 1352);
							return false;
						case SETPRO2:
							if (var != 1)
								return false;
							TeleportService.teleportTo(player, 220020000, 3024, 867, 363.125f, (byte) 5, TeleportAnimation.FADE_OUT_BEAM);
							return defaultCloseDialog(env, 1, 2);
					}
					break;
				case 204432: // Kargate
					switch (dialogActionId) {
						case QUEST_SELECT:
							if (var == 2)
								return sendQuestDialog(env, 1693);
							else if (var == 4)
								return sendQuestDialog(env, 2034);
							return false;
						case SETPRO3:
							if (var != 2 || !QuestService.questTimerStart(env, 240))
								return closeDialogWindow(env);
							balaurKilled.remove(player.getObjectId());
							spawn(213575, player, 248.78f, 259.28f, 227.74f, (byte) 94); // Crusader
							spawn(213575, player, 259.10f, 261.79f, 227.77f, (byte) 94); // 280818 Draconute Scout
							return defaultCloseDialog(env, 2, 3); // 3
						case SETPRO4:
							if (var == 4) {
								qs.setRewardGroup(0); // set default reward group to suppress warnings (both possible reward groups are identical)
								defaultCloseDialog(env, 4, 4, true, false); // reward
								TeleportService.teleportTo(player, 220020000, 246, 2401, 452.71896f, (byte) 46, TeleportAnimation.FADE_OUT_BEAM);
								return true;
							}
					}
					break;
			}
		}
		return false;
	}

	@Override
	public boolean onKillEvent(QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs == null || qs.getStatus() != QuestStatus.START)
			return false;

		if (qs.getQuestVarById(0) == 3) {
			int targetId = env.getTargetId();
			if (targetId == 213575 || targetId == 280818) {
				int killed = balaurKilled.merge(player.getObjectId(), 1, Integer::sum);
				if (killed == 2) {
					spawn(213575, player, 248.78f, 259.28f, 227.74f, (byte) 94); // Crusader
					spawn(213575, player, 259.10f, 261.79f, 227.77f, (byte) 94); // 280818 Draconute Scout
				} else if (killed == 4) {
					balaurKilled.remove(player.getObjectId());
					QuestService.questTimerEnd(env);
					if (kargateIsAlive(env)) {
						changeQuestStep(env, 3, 4);
						playQuestMovie(env, 158);
					} else {
						changeQuestStep(env, 3, 2);
						spawn(204432, player, 272.83f, 176.81f, 204.35f, (byte) 0);
					}
				}
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean onQuestTimerEndEvent(QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs == null || qs.getStatus() != QuestStatus.START)
			return false;

		if (qs.getQuestVarById(0) == 3) {
			deleteBalaur(env);
			if (kargateIsAlive(env)) {
				changeQuestStep(env, 3, 4);
				playQuestMovie(env, 158);
			} else {
				changeQuestStep(env, 3, 2);
				spawn(204432, player, 272.83f, 176.81f, 204.35f, (byte) 0);
			}
			return true;
		}
		return false;
	}

	@Override
	public boolean onLogOutEvent(QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs == null || qs.getStatus() != QuestStatus.START)
			return false;

		if (qs.getQuestVarById(0) == 3) {
			deleteBalaur(env);
			QuestService.questTimerEnd(env);
			changeQuestStep(env, 3, 2);
			if (!kargateIsAlive(env))
				spawn(204432, player, 272.83f, 176.81f, 204.35f, (byte) 0);
			return true;
		}
		return false;
	}

	@Override
	public boolean onEnterWorldEvent(QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs == null || qs.getStatus() != QuestStatus.START)
			return false;

		if (qs.getQuestVarById(0) == 3 && player.getWorldId() != 320040000) {
			QuestService.questTimerEnd(env);
			changeQuestStep(env, 3, 2);
			return true;
		}
		return false;
	}

	private boolean kargateIsAlive(QuestEnv env) {
		Npc kargate = env.getPlayer().getWorldMapInstance().getNpc(204432);
		return (kargate != null && !kargate.isDead());
	}

	private void deleteBalaur(QuestEnv env) {
		for (Npc npc : env.getPlayer().getWorldMapInstance().getNpcs(213575, 280818)) {
			npc.getController().delete();
		}
	}
}
