package quest.bare_truth;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.model.animations.TeleportAnimation;
import com.aionemu.gameserver.model.gameobjects.player.CustomPlayerState;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.questEngine.handlers.QuestMovie;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.services.instance.InstanceService;
import com.aionemu.gameserver.services.teleport.TeleportService;
import com.aionemu.gameserver.world.WorldMapInstance;
import com.aionemu.gameserver.world.WorldMapType;

import quest.AbyssCampaign;

/**
 * @author Artur, Pad
 */
public class _14030RetrievedMemory extends AbyssCampaign {

	private final static int[] npcs = { 790001, 700551, 205119, 700552, 203700 };
	private final static int[] mobs = { 215396, 215397, 215398, 215399, 215400 };

	public _14030RetrievedMemory() {
		super(14030);
	}

	@Override
	public void register() {
		qe.registerOnLevelChanged(questId);
		qe.registerOnEnterWorld(questId);
		qe.registerOnLogin(questId);
		for (int npc : npcs) {
			qe.registerQuestNpc(npc).addOnTalkEvent(questId);
		}
		qe.registerQuestNpc(214578).addOnCreditedKillEvent(questId);
		for (int mob : mobs) {
			qe.registerQuestNpc(mob).addOnKillEvent(questId);
		}
	}

	@Override
	public boolean onDialogEvent(final QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		int dialogActionId = env.getDialogActionId();
		int targetId = env.getTargetId();

		if (qs == null)
			return false;
		int var = qs.getQuestVarById(0);

		if (qs.getStatus() == QuestStatus.START) {
			switch (targetId) {
				case 203700: // Fasimedes
					switch (dialogActionId) {
						case QUEST_SELECT:
							if (var == 0) {
								return sendQuestDialog(env, 1011);
							}
							break;
						case SETPRO1:
							return defaultCloseDialog(env, 0, 1); // 1
					}
					break;
				case 790001: // Pernos
					switch (dialogActionId) {
						case QUEST_SELECT:
							if (var == 1) {
								return sendQuestDialog(env, 1352);
							} else if (var == 3) {
								return sendQuestDialog(env, 2034);
							}
							break;
						case SETPRO2:
							TeleportService.teleportTo(player, 210060000, 2012.37f, 438.231f, 126.020f, (byte) 7, TeleportAnimation.FADE_OUT_BEAM);
							return defaultCloseDialog(env, 1, 2); // 2
						case SETPRO4:
							if (var != 3)
								return false;
							giveQuestItem(env, 182215387, 1);
							TeleportService.teleportTo(player, WorldMapType.RESHANTA.getId(), 2246, 2186, 2191.424f, (byte) 30,
								TeleportAnimation.FADE_OUT_BEAM);
							return defaultCloseDialog(env, 3, 4); // 4
					}
					break;
				case 700551: // Fissure of Destiny
					if (dialogActionId == USE_OBJECT && var == 4) {
						WorldMapInstance newInstance = InstanceService.getNextAvailableInstance(WorldMapType.IDAB_PRO_L3.getId(), player);
						TeleportService.teleportTo(player, newInstance, 53.68f, 177f, 229.046f, (byte) 5, TeleportAnimation.FADE_OUT_BEAM);
						return true;
					}
					break;
				case 205119: // Hermione
					switch (dialogActionId) {
						case QUEST_SELECT:
							if (var == 4) {
								return sendQuestDialog(env, 2375);
							}
							break;
						case SETPRO5:
							return var == 4 && startFlight(env, 5, 74001, 18563, 18565);
					}
					break;
				case 700552: // Artifact of Memory
					if (dialogActionId == USE_OBJECT && var == 56) {
						if (player.isInCustomState(CustomPlayerState.WATCHING_CUTSCENE))
							return false;
						if (!changeQuestStep(env, 56, 56, true))
							return false;
						forParty(env, 56, peer -> changeQuestStep(peer, 56, 56, true));
						QuestMovie.playWithGroup(env, 429);
						return true;
					}
					break;
			}
		} else if (qs.getStatus() == QuestStatus.REWARD) {
			if (targetId == 203700) { // Fasimedes
				switch (dialogActionId) {
					case USE_OBJECT:
						return sendQuestDialog(env, 3739);
					case SELECT_QUEST_REWARD:
						return sendQuestDialog(env, 5);
					default: {
						return sendQuestEndDialog(env);
					}
				}
			}
		}
		return false;
	}

	@Override
	public void onMovieEndEvent(QuestEnv env, int movieId) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (movieId == 429 && env.getTargetId() == 700552 && qs != null && qs.getStatus() == QuestStatus.REWARD
			&& player.getWorldId() == WorldMapType.IDAB_PRO_L3.getId())
			TeleportService.teleportTo(player, 110010000, 1875, 1511, 812.675f, (byte) 120, TeleportAnimation.FADE_OUT_BEAM);
	}

	@Override
	public boolean onKillEvent(QuestEnv env) {
		if (env.getTargetId() == 214578)
			return shareKillProgress(env, 2, 3, false);
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);

		if (qs == null || qs.getStatus() != QuestStatus.START)
			return false;
		int step = qs.getQuestVars().getQuestVars();
		if (player.getWorldId() != WorldMapType.IDAB_PRO_L3.getId())
			return false;
		if (env.getTargetId() == 215400)
			return step == 55 && defeatOrissan(env, 55, false);
		return countDefender(env, step, 5, 215400);
	}

	@Override
	public boolean onEnterWorldEvent(QuestEnv env) {
		if (env.getPlayer().getWorldId() != WorldMapType.IDAB_PRO_L3.getId()) {
			QuestState qs = env.getPlayer().getQuestStateList().getQuestState(questId);

			if (qs != null && qs.getStatus() == QuestStatus.START) {
				int var0 = qs.getQuestVarById(0);
				if (var0 > 4 && var0 <= 56) {
					qs.setQuestVarById(0, 4);
					updateQuestStatus(env);
					return true;
				}
			}
		}
		return false;
	}

	@Override
	public void onLevelChangedEvent(Player player) {
		defaultOnLevelChangedEvent(player);
	}
}
