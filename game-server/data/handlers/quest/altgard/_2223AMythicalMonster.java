package quest.altgard;

import static com.aionemu.gameserver.model.DialogAction.*;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.handlers.QuestMovie;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.utils.PacketSendUtility;

/**
 * @author Mr. Poke, Gigi, vlog
 */
public class _2223AMythicalMonster extends AbstractQuestHandler {

	private final Map<Npc, Npc> summons = Collections.synchronizedMap(new WeakHashMap<>());

	public _2223AMythicalMonster() {
		super(2223);
	}

	@Override
	public void register() {
		qe.registerQuestNpc(203616).addOnQuestStart(questId);
		qe.registerQuestNpc(203616).addOnTalkEvent(questId);
		qe.registerQuestNpc(203620).addOnTalkEvent(questId);
		qe.registerQuestNpc(700134).addOnTalkEvent(questId);
		qe.registerQuestNpc(211621).addOnKillEvent(questId);
	}

	@Override
	public boolean onDialogEvent(final QuestEnv env) {
		Player player = env.getPlayer();
		int targetId = env.getTargetId();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		int dialogActionId = env.getDialogActionId();

		if (qs == null || qs.isStartable()) {
			if (targetId == 203616) { // Gefion
				if (dialogActionId == QUEST_SELECT) {
					return sendQuestDialog(env, 1011);
				} else {
					return sendQuestStartDialog(env);
				}
			}
		} else if (qs.getStatus() == QuestStatus.START) {
			int var = qs.getQuestVarById(0);
			switch (targetId) {
				case 203620: // Lamir
					switch (dialogActionId) {
						case QUEST_SELECT:
							if (var == 0) {
								return sendQuestDialog(env, 1352);
							}
							return var == 1 && sendQuestDialog(env, 1693);
						case SELECT3_1:
							if (var != 1)
								return false;
							if (player.getInventory().getItemCountByItemId(182203217) > 0)
								return sendQuestDialog(env, 1694);
							giveQuestItem(env, 182203217, 1);
							return sendQuestDialog(env, 1779);
						case SETPRO1:
							return defaultCloseDialog(env, 0, 1, 182203217, 1, 0, 0); // 1
						case FINISH_DIALOG:
							return sendQuestSelectionDialog(env);
					}
					break;
				case 700134: // Old Incense Burner
					return var == 1 && dialogActionId == USE_OBJECT && useBurner(env);
				case 203616: // Gefion
					switch (dialogActionId) {
						case QUEST_SELECT:
							if (var == 0) {
								return sendQuestDialog(env, 2716);
							}
							return false;
						case FINISH_DIALOG:
							return sendQuestSelectionDialog(env);
					}
			}
		} else if (qs.getStatus() == QuestStatus.REWARD) {
			if (targetId == 203616) { // Gefion
				switch (dialogActionId) {
					case QUEST_SELECT:
					case USE_OBJECT:
						return sendQuestDialog(env, 2375);
					case SELECT_QUEST_REWARD:
						long count = player.getInventory().getItemCountByItemId(182203217);
						if (count > 0)
							removeQuestItem(env, 182203217, count);
						return sendQuestDialog(env, 5);
					default: {
						return sendQuestEndDialog(env);
					}
				}
			}
		}
		return false;
	}

	private boolean useBurner(QuestEnv env) {
		Npc burner = (Npc) env.getVisibleObject();
		synchronized (burner) {
			Npc summon = summons.get(burner);
			if (summon != null && summon.isSpawned() && !summon.isDead())
				return false;
			if (!removeQuestItem(env, 182203217, 1)) {
				PacketSendUtility.sendMonologue(env.getPlayer(), 1100645);
				return true;
			}
			QuestMovie.playGroupFirst(env, 67);
			summons.put(burner, spawnNearby(211621, burner.getWorldMapInstance(), 1549, 888, 248, (byte) 60, 3));
			return true;
		}
	}

	@Override
	public boolean onKillEvent(QuestEnv env) {
		return defaultOnKillEvent(env, 211621, 1, true); // reward
	}
}
