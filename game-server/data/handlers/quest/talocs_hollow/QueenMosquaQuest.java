package quest.talocs_hollow;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.templates.spawns.SpawnTemplate;
import com.aionemu.gameserver.network.aion.serverpackets.SM_QUEST_ACTION.AbandonReason;
import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.services.QuestService;
import com.aionemu.gameserver.spawnengine.SpawnEngine;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.world.WorldMapType;

/**
 * @author Cheatkiller
 */
abstract class QueenMosquaQuest extends AbstractQuestHandler {

	private static final int HYAS = 799527;
	private static final int TALOCS_MIRAGE = 799503;
	private static final int KINQUID = 215467;
	private static final int QUEEN_MOSQUA = 215480;
	private static final int LAST_REWARD_GROUP = 3;

	protected QueenMosquaQuest(int questId) {
		super(questId);
	}

	@Override
	public void register() {
		qe.registerOnDie(questId);
		qe.registerOnLogin(questId);
		qe.registerOnLogOut(questId);
		qe.registerOnEnterWorld(questId);
		qe.registerOnQuestTimerEnd(questId);
		qe.registerQuestNpc(HYAS).addOnQuestStart(questId);
		qe.registerQuestNpc(TALOCS_MIRAGE).addOnTalkEvent(questId);
		qe.registerQuestNpc(KINQUID).addOnKillEvent(questId);
		qe.registerQuestNpc(QUEEN_MOSQUA).addOnKillEvent(questId);
	}

	@Override
	public boolean isWaitingForInteractionWith(Player player, int npcId) {
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		return npcId == TALOCS_MIRAGE && qs != null && qs.getStatus() == QuestStatus.REWARD;
	}

	@Override
	public boolean onDialogEvent(QuestEnv env) {
		QuestState qs = env.getPlayer().getQuestStateList().getQuestState(questId);
		if (env.getTargetId() == HYAS && (qs == null || qs.isStartable())) {
			if (env.getDialogActionId() == QUEST_SELECT)
				return sendQuestDialog(env, 4762);
			return sendTimedQuestStartDialog(env, 480);
		}
		if (env.getTargetId() != TALOCS_MIRAGE || qs == null || qs.getStatus() != QuestStatus.REWARD)
			return false;
		if (env.getDialogActionId() == USE_OBJECT)
			return sendQuestDialog(env, 10002);

		// The number of elapsed timers at the kill determines both the reward page and the payout.
		qs.setRewardGroup(qs.getQuestVars().getQuestVars());
		return sendQuestEndDialog(env);
	}

	@Override
	public boolean onKillEvent(QuestEnv env) {
		Player player = env.getPlayer();
		// Expiry can advance the step and arm the next timer while the queen is dying.
		synchronized (player.getController().getQuestTimers()) {
			QuestState qs = player.getQuestStateList().getQuestState(questId);
			if (qs == null || qs.getStatus() != QuestStatus.START)
				return false;
			int step = qs.getQuestVarById(0);
			if (step > LAST_REWARD_GROUP)
				return false;
			if (env.getTargetId() == QUEEN_MOSQUA) {
				if (step < LAST_REWARD_GROUP)
					QuestService.questTimerEnd(env);
				return changeQuestStep(env, step, step, true);
			}
			if (env.getTargetId() != KINQUID)
				return false;
		}

		Npc kinquid = (Npc) env.getVisibleObject();
		SpawnTemplate spawn = SpawnEngine.newSingleTimeSpawn(kinquid.getWorldId(), QUEEN_MOSQUA, kinquid.getX(), kinquid.getY(), kinquid.getZ(),
			(byte) 0, kinquid, null);
		Npc queen = (Npc) SpawnEngine.spawnObject(spawn, kinquid.getInstanceId());
		if (queen == null)
			return false;
		ThreadPoolManager.getInstance().schedule(() -> queen.getController().deleteIfAliveOrCancelRespawn(), 65_000);
		return true;
	}

	@Override
	public boolean onQuestTimerEndEvent(QuestEnv env) {
		QuestState qs = env.getPlayer().getQuestStateList().getQuestState(questId);
		if (qs == null || qs.getStatus() != QuestStatus.START)
			return false;
		int step = qs.getQuestVarById(0);
		if (step >= LAST_REWARD_GROUP)
			return false;
		if (step + 1 < LAST_REWARD_GROUP && !QuestService.questTimerStart(env, 240))
			return false;
		return changeQuestStep(env, step, step + 1);
	}

	@Override
	public boolean onDieEvent(QuestEnv env) {
		return abandonIfWorking(env.getPlayer());
	}

	@Override
	public boolean onEnterWorldEvent(QuestEnv env) {
		return env.getPlayer().getWorldId() != WorldMapType.TALOCS_HOLLOW.getId() && abandonIfWorking(env.getPlayer());
	}

	@Override
	public void onLoginEvent(QuestEnv env) {
		// A persisted run can outlive its timer if the server stopped before logout.
		abandonIfWorking(env.getPlayer());
	}

	@Override
	public boolean onLogOutEvent(QuestEnv env) {
		return abandonIfWorking(env.getPlayer());
	}

	private boolean abandonIfWorking(Player player) {
		synchronized (player.getController().getQuestTimers()) {
			QuestState qs = player.getQuestStateList().getQuestState(questId);
			return qs != null && qs.getStatus() == QuestStatus.START && QuestService.abandonQuest(player, questId, AbandonReason.REMOVED_BY_QUEST);
		}
	}
}
