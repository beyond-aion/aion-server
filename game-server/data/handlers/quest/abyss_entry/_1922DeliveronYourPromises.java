package quest.abyss_entry;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.model.animations.TeleportAnimation;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.services.instance.InstanceService;
import com.aionemu.gameserver.services.teleport.TeleportService;
import com.aionemu.gameserver.world.WorldMapInstance;
import com.aionemu.gameserver.world.WorldMapType;

/**
 * @author Hellboy, aion4Free, Gigi, Rolandas, vlog
 */
public class _1922DeliveronYourPromises extends ArenaTrial {

	public _1922DeliveronYourPromises() {
		super(1922);
	}

	@Override
	public void register() {
		qe.registerOnQuestCompleted(questId);
		qe.registerOnQuestTimerEnd(questId);
		qe.registerOnEnterWorld(questId);
		qe.registerQuestNpc(203830).addOnTalkEvent(questId);
		qe.registerQuestNpc(203901).addOnTalkEvent(questId);
		qe.registerQuestNpc(203764).addOnTalkEvent(questId);
		int[] mobs = { 210794, 210802, 210791, 210798, 210781, 213580, 213581, 213582 };
		for (int mob : mobs)
			qe.registerQuestNpc(mob).addOnKillEvent(questId);
	}

	@Override
	public boolean onDialogEvent(QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs == null)
			return false;
		int var = qs.getQuestVarById(0);
		int targetId = env.getTargetId();

		if (qs.getStatus() == QuestStatus.START) {
			switch (targetId) {
				case 203830: // Fuchsia
					switch (env.getDialogActionId()) {
						case QUEST_SELECT:
							if (var == 0) {
								return sendQuestDialog(env, 1011);
							}
							return false;
						case SETPRO12:
							return defaultCloseDialog(env, 0, 4); // 4
						case FINISH_DIALOG:
							return sendQuestSelectionDialog(env);
					}
					break;
				case 203901: // Telemachus
					switch (env.getDialogActionId()) {
						case USE_OBJECT:
							if (var == 7)
								return sendQuestDialog(env, 3739);
							return false;
						// Should be removed (it's for backward compatibility)
						// Epeios sets REWARD status now and doesn't reach this part
						case SELECT_QUEST_REWARD:
							if (var == 7) {
								qs.setStatus(QuestStatus.REWARD);
								updateQuestStatus(env);
								return sendQuestDialog(env, 6);
							}
					}
					break;
				case 203764: // Epeios
					return arenaDialog(env, qs);
			}
		} else if (qs.getStatus() == QuestStatus.REWARD) {
			if (targetId == 203901) { // Telemachus
				if (env.getDialogActionId() == USE_OBJECT)
					return sendQuestDialog(env, 3739);
				else if (env.getDialogActionId() == SELECT_QUEST_REWARD)
					return sendQuestDialog(env, 6);
				else {
					qs.setRewardGroup(1); // always reward group 1 since other choices than arena are not available anymore
					return sendQuestEndDialog(env);
				}
			}
		}
		return false;
	}

	@Override
	protected void enterArena(QuestEnv env) {
		Player player = env.getPlayer();
		WorldMapInstance arena = InstanceService.getNextAvailableInstance(WorldMapType.SANCTUM_UNDERGROUND_ARENA.getId(), player);
		TeleportService.teleportTo(player, arena, 276, 293, 163, (byte) 90, TeleportAnimation.FADE_OUT_BEAM);
	}

	@Override
	public boolean onKillEvent(QuestEnv env) {
		QuestState qs = env.getPlayer().getQuestStateList().getQuestState(questId);
		return switch (env.getTargetId()) {
			case 210794, 210802 -> recordHuntKill(env, qs, 1);
			case 210791, 210798 -> recordHuntKill(env, qs, 2);
			case 210781 -> recordHuntKill(env, qs, 3);
			case 213580, 213581, 213582 -> recordArenaKill(env, qs, 166);
			default -> false;
		};
	}

	@Override
	public boolean onQuestTimerEndEvent(QuestEnv env) {
		if (!failArena(env))
			return false;
		Player player = env.getPlayer();
		TeleportService.teleportTo(player, 110010000, 1466.036f, 1337.2749f, 566.41583f, (byte) 86, TeleportAnimation.FADE_OUT_BEAM);
		return true;
	}

	@Override
	public boolean onEnterWorldEvent(QuestEnv env) {
		return startArena(env, 310080000, 165);
	}

	@Override
	public void onMovieEndEvent(QuestEnv env, int movieId) {
		if (handleArenaMovie(env, 310080000, movieId, 165, 166))
			TeleportService.teleportTo(env.getPlayer(), 110010000, 1466.036f, 1337.2749f, 566.41583f, (byte) 86);
	}

	@Override
	public void onQuestCompletedEvent(QuestEnv env) {
		defaultOnQuestCompletedEvent(env, 1921);
	}
}
