package quest.morheim;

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
 * @author Ritsu, Pad, Birthright
 */
public class _24026AHandfromEachSide extends AbyssGateDefenseQuest {

	private static final int AEGIR = 204301, TAISAN = 204403, KARGATE = 204432;
	private static final int AETHER_KEY = 182215371, DRIED_ELIM_ROOT = 182215372;
	private static final int[] PRE_QUESTS = { 24025, 24024, 24023, 24022, 24021, 24020 };

	public _24026AHandfromEachSide() {
		super(24026, WorldMapType.NIDALBER.getId(), KARGATE, 158);
	}

	@Override
	public void register() {
		super.register();
		qe.registerQuestNpc(AEGIR).addOnTalkEvent(questId);
		qe.registerQuestNpc(TAISAN).addOnTalkEvent(questId);
	}

	@Override
	public boolean onDialogEvent(QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs == null)
			return false;
		int var = qs.getQuestVarById(0);

		if (qs.getStatus() == QuestStatus.REWARD) {
			return env.getTargetId() == AEGIR && onRewardDialog(env, qs);
		} else if (qs.getStatus() != QuestStatus.START) {
			return false;
		}

		switch (env.getTargetId()) {
			case AEGIR:
				if (var != 0)
					return false;
				switch (env.getDialogActionId()) {
					case QUEST_SELECT:
						return sendQuestDialog(env, isAethertech(player) ? 1011 : 2716);
					case SELECT1_1:
						playQuestMovie(env, 222);
						return sendQuestDialog(env, 1012);
					case SELECT6_1:
						playQuestMovie(env, 86);
						return sendQuestDialog(env, 2717);
					case SETPRO1:
						defaultCloseDialog(env, 0, 1, AETHER_KEY, 1);
						return teleportInMorheim(player, 2792, 480, 266.25f, (byte) 25);
				}
				break;
			case TAISAN:
				if (var != 1)
					return false;
				switch (env.getDialogActionId()) {
					case QUEST_SELECT:
						return sendQuestDialog(env, 1352);
					case SETPRO2:
						defaultCloseDialog(env, 1, STEP_READY, DRIED_ELIM_ROOT, 1);
						return teleportInMorheim(player, 3024, 867, 363.125f, (byte) 5);
				}
				break;
			case KARGATE:
				switch (env.getDialogActionId()) {
					case QUEST_SELECT:
						if (var == STEP_READY)
							return sendQuestDialog(env, isAethertech(player) ? 1693 : 3057);
						return var == STEP_GATE_DESTROYED && sendQuestDialog(env, 2034);
					case SETPRO3:
						return startDefense(env);
					case SETPRO4:
						if (var != STEP_GATE_DESTROYED)
							return false;
						defaultCloseDialog(env, STEP_GATE_DESTROYED, STEP_GATE_DESTROYED, true, false);
						return teleportInMorheim(player, 246, 2401, 452.71896f, (byte) 46);
				}
				break;
		}
		return false;
	}

	private boolean onRewardDialog(QuestEnv env, QuestState qs) {
		if (env.getDialogActionId() == USE_OBJECT || env.getDialogActionId() == QUEST_SELECT)
			return sendQuestDialog(env, 2375);
		qs.setRewardGroup(isAethertech(env.getPlayer()) ? 0 : 1);
		boolean handled = sendQuestEndDialog(env);
		if (qs.getStatus() == QuestStatus.COMPLETE) {
			for (int itemId : new int[] { AETHER_KEY, DRIED_ELIM_ROOT })
				removeQuestItem(env, itemId, env.getPlayer().getInventory().getItemCountByItemId(itemId));
		}
		return handled;
	}

	private boolean teleportInMorheim(Player player, float x, float y, float z, byte heading) {
		TeleportService.teleportTo(player, WorldMapType.MORHEIM.getId(), x, y, z, heading, TeleportAnimation.FADE_OUT_BEAM);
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
