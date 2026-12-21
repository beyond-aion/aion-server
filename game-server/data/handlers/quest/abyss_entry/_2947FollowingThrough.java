package quest.abyss_entry;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.animations.TeleportAnimation;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.services.instance.InstanceService;
import com.aionemu.gameserver.services.teleport.TeleportService;

/**
 * Meet Kvasir (204053) and choose your mission.<br>
 * -- Choice 2 --<br>
 * Talk with Aegir (204301).<br>
 * Get the Golden Helmet of Urgasch (182207037) (Statue of Urgasch, 700268) and take it to Aegir.<br>
 * -- Choice 1 --<br>
 * Talk with Aegir.<br>
 * Defeat the fierce creatures of Morheim:<br>
 * Guzzling Kurin (212396) (3),<br>
 * Klaw Scouter (212611) (3),<br>
 * Dark Lake Spirit (212408) (3).<br>
 * Report the result to Aegir.<br>
 * -- Choice 0 --<br>
 * Talk with Garm (204089).<br>
 * Defeat Spirit of Underground Arena in the Triniel Underground Arena(10):<br>
 * Warrior Spirit (213583),<br>
 * Mage Spirit (213584).<br>
 * You succeeded! Talk with Garm.<br>
 * You failed! Talk with Garm again.<br>
 * 
 * @author Hellboy, aion4Free, Gigi, vlog
 */
public class _2947FollowingThrough extends ArenaTrial {

	public _2947FollowingThrough() {
		super(2947);
	}

	@Override
	public void register() {
		int[] npcs = { 204053, 204301, 204089, 700268 };
		int[] mobs = { 212396, 212397, 212611, 212612, 212408, 212409, 213583, 213584 };
		qe.registerOnQuestCompleted(questId);
		qe.registerOnQuestTimerEnd(questId);
		qe.registerOnEnterWorld(questId);
		for (int npc : npcs) {
			qe.registerQuestNpc(npc).addOnTalkEvent(questId);
		}
		for (int mob : mobs) {
			qe.registerQuestNpc(mob).addOnKillEvent(questId);
		}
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

		if (qs.getStatus() == QuestStatus.START) {
			switch (targetId) {
				case 204053: // Kvasir
					switch (dialogActionId) {
						case QUEST_SELECT:
							if (var == 0) {
								return sendQuestDialog(env, 1011);
							} else if (var == 4) {
								return sendQuestDialog(env, 1019);
							}
							return false;
						case SETPRO12:
							if (var == 0) {
								return defaultCloseDialog(env, 0, 4); // 4
							} else if (var == 4) {
								return defaultCloseDialog(env, 4, 4);
							}
							return false;
						case FINISH_DIALOG:
							if (var == 0) {
								return defaultCloseDialog(env, 0, 0);
							}
					}
					break;
				case 204301: // Aegir
					switch (dialogActionId) {
						case USE_OBJECT:
							if (var == 7) {
								return sendQuestDialog(env, 3739);
							}
							return false;
						case SELECT_QUEST_REWARD:
							updateQuestStatus(env);
							return sendQuestDialog(env, 6);
					}
					break;
				case 204089: // Garm
					return arenaDialog(env, qs);
				case 700268: // Statue of Urgasch
					if (var == 9 && dialogActionId == USE_OBJECT) {
						return true; // loot
					}
			}
		} else if (qs.getStatus() == QuestStatus.REWARD) {
			if (targetId == 204301) { // Aegir
				if (env.getDialogActionId() == USE_OBJECT)
					return sendQuestDialog(env, 3739);
				else {
					qs.setRewardGroup(1); // not variable anymore (previously you had 3 choices how to finish the quest), so always reward group 1
					return sendQuestEndDialog(env);
				}
			}
		}
		return false;
	}

	@Override
	protected void enterArena(QuestEnv env) {
		Player player = env.getPlayer();
		var entrance = DataManager.PORTAL_LOC_DATA.getPortalLoc(3200900);
		var arena = InstanceService.getNextAvailableInstance(entrance.getWorldId(), player);
		TeleportService.teleportTo(player, arena, entrance.getX(), entrance.getY(), entrance.getZ(), entrance.getH(), TeleportAnimation.FADE_OUT_BEAM);
	}

	@Override
	public boolean onKillEvent(QuestEnv env) {
		QuestState qs = env.getPlayer().getQuestStateList().getQuestState(questId);
		return switch (env.getTargetId()) {
			case 212396, 212397 -> recordHuntKill(env, qs, 1);
			case 212611, 212612 -> recordHuntKill(env, qs, 2);
			case 212408, 212409 -> recordHuntKill(env, qs, 3);
			case 213583, 213584 -> recordArenaKill(env, qs, 168);
			default -> false;
		};
	}

	@Override
	public boolean onQuestTimerEndEvent(QuestEnv env) {
		if (!failArena(env))
			return false;
		Player player = env.getPlayer();
		TeleportService.teleportTo(player, 120010000, 1006.1f, 1526, 222.2f, (byte) 90, TeleportAnimation.FADE_OUT_BEAM);
		return true;
	}

	@Override
	public boolean onEnterWorldEvent(QuestEnv env) {
		return startArena(env, 320090000, 167);
	}

	@Override
	public void onMovieEndEvent(QuestEnv env, int movieId) {
		if (handleArenaMovie(env, 320090000, movieId, 167, 168))
			TeleportService.teleportTo(env.getPlayer(), 120010000, 1006.1f, 1526, 222.2f, (byte) 90);
	}

	@Override
	public void onQuestCompletedEvent(QuestEnv env) {
		defaultOnQuestCompletedEvent(env, 2946);
	}
}
