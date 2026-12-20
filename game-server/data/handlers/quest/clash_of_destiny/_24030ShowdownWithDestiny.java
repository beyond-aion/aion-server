package quest.clash_of_destiny;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.model.animations.TeleportAnimation;
import com.aionemu.gameserver.model.gameobjects.Npc;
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
 * @author Enomine
 */
public class _24030ShowdownWithDestiny extends AbyssCampaign {

	private final static int[] mobs = { 798346, 798344, 798342, 798345, 798343 };

	public _24030ShowdownWithDestiny() {
		super(24030);
	}

	@Override
	public void register() {
		int[] npc_ids = { 204206, 204207, 203550, 700551, 205020, 204052 };
		qe.registerOnEnterWorld(questId);
		qe.registerOnLogin(questId);
		qe.registerOnLevelChanged(questId);
		qe.registerQuestNpc(798346).addOnAttackEvent(questId);
		qe.registerQuestNpc(798346).addOnSpellAppliedEvent(questId);
		qe.registerQuestNpc(214591).addOnKillEvent(questId);
		for (int npc : mobs)
			qe.registerQuestNpc(npc).addOnKillEvent(questId);
		for (int npc_id : npc_ids)
			qe.registerQuestNpc(npc_id).addOnTalkEvent(questId);
	}

	@Override
	public boolean onDialogEvent(QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		int targetId = env.getTargetId();
		int dialogActionId = env.getDialogActionId();
		if (qs == null)
			return false;
		if (qs.getStatus() == QuestStatus.START) {
			int var = qs.getQuestVarById(0);
			switch (targetId) {
				case 204206:// Cavalorn
					switch (dialogActionId) {
						case QUEST_SELECT:
							if (var == 0)
								return sendQuestDialog(env, 1011);
							return false;
						case SETPRO1:
							return defaultCloseDialog(env, 0, 1); // 1
					}
					break;
				case 204207:// Kasir
					switch (dialogActionId) {
						case QUEST_SELECT:
							if (var == 1)
								return sendQuestDialog(env, 1352);
							return false;
						case SETPRO2:
							TeleportService.teleportTo(player, WorldMapType.ISHALGEN.getId(), 389, 1896, 327, (byte) 61, TeleportAnimation.FADE_OUT_BEAM);
							return defaultCloseDialog(env, 1, 2);
					}
					break;
				case 203550:// Munin
					switch (dialogActionId) {
						case QUEST_SELECT:
							if (var == 2)
								return sendQuestDialog(env, 1693);
							if (var == 3)
								return sendQuestDialog(env, 2034);
							if (var == 4)
								return sendQuestDialog(env, 2375);
							if (var == 8)
								return sendQuestDialog(env, 3739);
							return false;
						case SETPRO3:
							return defaultCloseDialog(env, 2, 3);
						case CHECK_USER_HAS_QUEST_ITEM: {
							long count = player.getInventory().getItemCountByItemId(182215391);
							if (var == 3 && count > 0) {
								removeQuestItem(env, 182215391, count);
								changeQuestStep(env, var, 4);
								return sendQuestDialog(env, 10000);
							}
							return sendQuestDialog(env, 10001);
						}
						case SETPRO5: {
							if (var != 4)
								return false;
							giveQuestItem(env, workItems.get(0).getItemId(), workItems.get(0).getCount());
							giveQuestItem(env, workItems.get(1).getItemId(), workItems.get(1).getCount());
							long oldItems = player.getInventory().getItemCountByItemId(182215391);
							if (oldItems > 0)
								removeQuestItem(env, 182215391, oldItems);
							TeleportService.teleportTo(player, WorldMapType.RESHANTA.getId(), 2246, 2186, 2191, (byte) 10, TeleportAnimation.FADE_OUT_BEAM);
							return defaultCloseDialog(env, 4, 5);
						}
						case SET_SUCCEED:
							if (var == 8) {
								changeQuestStep(env, 8, 8, true);
								TeleportService.teleportTo(player, 120010000, 1275, 1192, 241, (byte) 30, TeleportAnimation.FADE_OUT_BEAM);
								return closeDialogWindow(env);
							}
					}
					break;
				case 700551: // Fissure of Destiny
					if (dialogActionId == USE_OBJECT && var == 5) {
						WorldMapInstance newInstance = InstanceService.getNextAvailableInstance(WorldMapType.IDAB_PRO_D3.getId(), player);
						TeleportService.teleportTo(player, newInstance, 52, 174, 229);
						return true;
					}
					break;
				case 205020:// Hagen
					switch (dialogActionId) {
						case QUEST_SELECT:
							return var == 5 && sendQuestDialog(env, 2716);
						case SETPRO6:
							return var == 5 && startFlight(env, 6, 75001, 18567, 18570);
					}
					break;
			}
		}
		if (targetId == 204052 && qs.getStatus() == QuestStatus.REWARD) {// Vidar
			switch (dialogActionId) {
				case USE_OBJECT:
					return sendQuestDialog(env, 10002);
				default: {
					return sendQuestEndDialog(env);
				}
			}

		}
		return false;
	}

	@Override
	public boolean onKillEvent(QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (env.getTargetId() == 214591) {
			if (!claim((Npc) env.getVisibleObject()))
				return false;
			if (qs != null && qs.getStatus() == QuestStatus.START && qs.getQuestVars().getQuestVars() == 7)
				changeQuestStep(env, 7, 8);
			forParty(env, 7, peer -> changeQuestStep(peer, 7, 8));
			return true;
		}
		if (player.getWorldId() != WorldMapType.IDAB_PRO_D3.getId() || qs == null || qs.getStatus() != QuestStatus.START)
			return false;
		if (env.getTargetId() == 798346)
			return finishGuardian(env, 7);
		Npc npc = (Npc) env.getVisibleObject();
		if (player.isDead() || qs.getQuestVarById(0) != 6 || qs.getQuestVarById(1) > 49 || !claim(npc))
			return false;
		var party = participants(env, member -> member.getQuestVarById(0) == 6 && member.getQuestVarById(1) <= 49);
		boolean last = party.stream().anyMatch(peer -> state(peer).getQuestVarById(1) == 49);
		if (last && !spawnBoss(npc, 798346))
			return false;
		for (QuestEnv peer : party) {
			QuestState member = state(peer);
			int kills = member.getQuestVarById(1);
			if (kills == 49)
				member.setQuestVar(7);
			else
				member.setQuestVarById(1, kills + 1);
			updateQuestStatus(peer);
		}
		return true;
	}

	@Override
	public boolean onAttackEvent(QuestEnv env) {
		Npc npc = (Npc) env.getVisibleObject();
		if (npc.isDead() || npc.getLifeStats().getHpPercentage() > 30)
			return false;
		Player player = npc.getTarget() instanceof Player target ? target : env.getPlayer();
		return finishGuardian(new QuestEnv(npc, player, questId), 7);
	}

	@Override
	public void onSpellAppliedEvent(QuestEnv env) {
		finishGuardian(env, 3);
	}

	private boolean finishGuardian(QuestEnv env, int step) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		Npc npc = (Npc) env.getVisibleObject();
		if (player.isDead() || qs == null || qs.getStatus() != QuestStatus.START || qs.getQuestVars().getQuestVars() != step || !claim(npc))
			return false;
		if (!npc.isDead()) {
			npc.setTarget(null);
			npc.getController().die(player);
		}
		changeQuestStep(env, step, step + 1);
		if (step == 7)
			forParty(env, 7, peer -> changeQuestStep(peer, 7, 8));
		QuestMovie.playGroupFirst(env, 893);
		spawnNearby(203550, npc, 10);
		return true;
	}

	@Override
	public void onLoginEvent(QuestEnv env) {
		resetInstanceProgress(env);
	}

	@Override
	public boolean onEnterWorldEvent(QuestEnv env) {
		return env.getPlayer().getWorldId() != WorldMapType.IDAB_PRO_D3.getId() && resetInstanceProgress(env);
	}

	private boolean resetInstanceProgress(QuestEnv env) {
		QuestState qs = env.getPlayer().getQuestStateList().getQuestState(questId);
		if (qs == null || qs.getStatus() != QuestStatus.START || qs.getQuestVarById(0) <= 5)
			return false;
		qs.setQuestVar(5);
		updateQuestStatus(env);
		return true;
	}

	@Override
	public void onLevelChangedEvent(Player player) {
		defaultOnLevelChangedEvent(player);
	}
}
