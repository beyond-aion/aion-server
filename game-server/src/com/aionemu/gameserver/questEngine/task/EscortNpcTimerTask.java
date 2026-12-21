package com.aionemu.gameserver.questEngine.task;

import java.util.concurrent.Future;

import com.aionemu.gameserver.model.TaskId;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.serverpackets.SM_QUEST_ACTION;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.world.World;

/**
 * Periodic check of an escorted NPC: the owner has to stay within range with the quest active on the escort step.
 */
public class EscortNpcTimerTask implements Runnable {

	private final int questId;
	private final int playerObjectId;
	private final Npc npc;
	private final Future<?> followTask;
	private final int intervalMillis;
	private final float maxRange;
	private final int progressStep;
	private final int rollbackStep;
	private final int[] warningElapsedMillis;
	private final int[] warningMessageIds;
	private long elapsedMillis;

	public EscortNpcTimerTask(int questId, int playerObjectId, Npc npc, Future<?> followTask, int intervalMillis, float maxRange, int progressStep,
		int rollbackStep, int[] warningElapsedMillis, int[] warningMessageIds) {
		this.questId = questId;
		this.playerObjectId = playerObjectId;
		this.npc = npc;
		this.followTask = followTask;
		this.intervalMillis = intervalMillis;
		this.maxRange = maxRange;
		this.progressStep = progressStep;
		this.rollbackStep = rollbackStep;
		this.warningElapsedMillis = warningElapsedMillis == null ? new int[0] : warningElapsedMillis;
		this.warningMessageIds = warningMessageIds == null ? new int[0] : warningMessageIds;
	}

	@Override
	public void run() {
		if (!npc.isSpawned() || npc.isDead()) {
			npc.getController().cancelTask(TaskId.QUEST_ESCORT);
			return;
		}

		Player player = World.getInstance().getPlayer(playerObjectId);
		QuestState qs = player == null ? null : player.getQuestStateList().getQuestState(questId);
		if (player != null && qs != null && qs.getStatus() == QuestStatus.START) {
			if (qs.getQuestVarById(0) == progressStep && PositionUtil.isInRange(npc, player, maxRange)) {
				for (int i = 0; i < warningElapsedMillis.length && i < warningMessageIds.length; i++) {
					if (elapsedMillis == warningElapsedMillis[i])
						PacketSendUtility.sendMessage(player, npc, warningMessageIds[i]);
				}
				elapsedMillis += intervalMillis;
				return;
			}
			if (qs.getQuestVarById(0) != rollbackStep) {
				qs.setQuestVarById(0, rollbackStep);
				PacketSendUtility.sendPacket(player, SM_QUEST_ACTION.update(qs));
			}
		}

		if (player != null)
			player.getController().cancelTaskIfPresent(TaskId.QUEST_FOLLOW, followTask);
		npc.getController().cancelTask(TaskId.QUEST_ESCORT);
		if (npc.isSpawned() && !npc.isDead())
			npc.getController().die();
	}
}
