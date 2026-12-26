package quest.eltnen;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.model.animations.TeleportAnimation;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.services.teleport.TeleportService;
import com.aionemu.gameserver.world.WorldMapType;

import quest.abyss_entry.AbyssGateDefenseQuest;

/**
 * @author Artur, Birthright
 */
public class _14026ALoneDefense extends AbyssGateDefenseQuest {

	private static final int TELEMACHUS = 203901, MABANGTAH = 204020, KIMEIA = 204044;
	private static final int GARDUGUS_REPORT = 182215322, SECRET_REMEDY_OF_DEFENSE = 182215324;
	private static final int[] PRE_QUESTS = { 14020, 14021, 14022, 14023, 14024, 14025 };

	public _14026ALoneDefense() {
		super(14026, WorldMapType.GERANAIA.getId(), KIMEIA, 157);
	}

	@Override
	public void register() {
		super.register();
		qe.registerQuestNpc(TELEMACHUS).addOnTalkEvent(questId);
		qe.registerQuestNpc(MABANGTAH).addOnTalkEvent(questId);
	}

	@Override
	public boolean onDialogEvent(QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs == null)
			return false;
		int var = qs.getQuestVarById(0);

		if (qs.getStatus() == QuestStatus.REWARD) {
			return env.getTargetId() == TELEMACHUS && onRewardDialog(env, qs);
		} else if (qs.getStatus() != QuestStatus.START) {
			return false;
		}

		switch (env.getTargetId()) {
			case TELEMACHUS:
				if (var != 0)
					return false;
				switch (env.getDialogActionId()) {
					case QUEST_SELECT:
						return sendQuestDialog(env, isAethertech(player) ? 1011 : 2716);
					case SELECT1_1:
					case SELECT6_1:
						playQuestMovie(env, 351);
						return sendQuestDialog(env, env.getDialogActionId());
					case SETPRO1:
						defaultCloseDialog(env, 0, 1);
						return teleportInEltnen(player, 1596.1948f, 1529.9152f, 317, (byte) 120);
				}
				break;
			case MABANGTAH:
				if (var != 1)
					return false;
				switch (env.getDialogActionId()) {
					case QUEST_SELECT:
						return sendQuestDialog(env, isAethertech(player) ? 1352 : 3057);
					case SETPRO2:
						defaultCloseDialog(env, 1, STEP_READY, SECRET_REMEDY_OF_DEFENSE, 1);
						return teleportInEltnen(player, 2500.15f, 780.9f, 409, (byte) 15);
				}
				break;
			case KIMEIA:
				switch (env.getDialogActionId()) {
					case QUEST_SELECT:
						if (var == STEP_READY)
							return sendQuestDialog(env, isAethertech(player) ? 1693 : 3398);
						return var == STEP_GATE_DESTROYED && sendQuestDialog(env, 2034);
					case SETPRO3:
						return startDefense(env);
					case SETPRO4:
						if (var != STEP_GATE_DESTROYED)
							return false;
						defaultCloseDialog(env, STEP_GATE_DESTROYED, STEP_GATE_DESTROYED, true, false);
						return teleportInEltnen(player, 271.69f, 2787.04f, 272.47f, (byte) 50);
				}
				break;
		}
		return false;
	}

	private boolean onRewardDialog(QuestEnv env, QuestState qs) {
		boolean isAethertech = isAethertech(env.getPlayer());
		if (env.getDialogActionId() == USE_OBJECT || env.getDialogActionId() == QUEST_SELECT)
			return sendQuestDialog(env, isAethertech ? 2375 : 3739);
		qs.setRewardGroup(isAethertech ? 0 : 1);
		boolean handled = sendQuestEndDialog(env);
		if (qs.getStatus() == QuestStatus.COMPLETE)
			removeQuestItem(env, GARDUGUS_REPORT, env.getPlayer().getInventory().getItemCountByItemId(GARDUGUS_REPORT));
		return handled;
	}

	private boolean teleportInEltnen(Player player, float x, float y, float z, byte heading) {
		TeleportService.teleportTo(player, WorldMapType.ELTNEN.getId(), x, y, z, heading, TeleportAnimation.FADE_OUT_BEAM);
		return true;
	}

	@Override
	public void onQuestCompletedEvent(QuestEnv env) {
		defaultOnQuestCompletedEvent(env, PRE_QUESTS);
	}

	@Override
	public void onLevelChangedEvent(Player player) {
		defaultOnLevelChangedEvent(player, PRE_QUESTS);
	}
}
