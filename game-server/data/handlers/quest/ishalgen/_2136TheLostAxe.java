package quest.ishalgen;

import static com.aionemu.gameserver.model.DialogAction.*;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.aionemu.gameserver.controllers.observer.DeathObserver;
import com.aionemu.gameserver.model.gameobjects.Item;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.serverpackets.SM_DIALOG_WINDOW;
import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.handlers.HandlerResult;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.services.QuestService;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.world.World;

/**
 * @author Rhys2002, Hellboy
 */
public class _2136TheLostAxe extends AbstractQuestHandler {

	private final static int[] npc_ids = { 700146, 790009 };

	private final Map<Integer, Npc> summonedNpcs = new ConcurrentHashMap<>(); // by the object ID of the player who found the axe

	public _2136TheLostAxe() {
		super(2136);
	}

	@Override
	public void register() {
		qe.registerQuestItem(182203130, questId);
		qe.registerOnLogin(questId);
		for (int npc_id : npc_ids)
			qe.registerQuestNpc(npc_id).addOnTalkEvent(questId);
	}

	@Override
	public boolean onDialogEvent(final QuestEnv env) {
		final Player player = env.getPlayer();
		int targetId = 0;
		final QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (env.getVisibleObject() instanceof Npc)
			targetId = ((Npc) env.getVisibleObject()).getNpcId();

		if (qs == null || qs.isStartable()) {
			if (env.getDialogActionId() == QUEST_ACCEPT_1) {
				QuestService.startQuest(env);
				PacketSendUtility.sendPacket(player, new SM_DIALOG_WINDOW(0, 0));
				return true;
			} else
				PacketSendUtility.sendPacket(player, new SM_DIALOG_WINDOW(0, 0));
		}

		if (qs == null)
			return false;

		int var = qs.getQuestVarById(0);

		// someone else's NPC must not be used, as it leaves after the reward and its summoner would lose it
		if (targetId == 790009 && summonedNpcs.get(player.getObjectId()) != env.getVisibleObject())
			return false;

		if (qs.getStatus() == QuestStatus.REWARD) {
			if (targetId == 790009) {
				Npc npc = (Npc) env.getVisibleObject();
				if (env.getDialogActionId() == QUEST_SELECT && qs.getQuestVarById(0) == 2)
					playQuestMovie(env, 216);
				boolean handled = sendQuestEndDialog(env);
				if (qs.getStatus() == QuestStatus.COMPLETE && summonedNpcs.remove(player.getObjectId(), npc))
					ThreadPoolManager.getInstance().schedule(() -> npc.getController().delete(), 10000);
				return handled;
			}
		} else if (qs.getStatus() != QuestStatus.START)
			return false;

		if (targetId == 790009) {
			switch (env.getDialogActionId()) {
				case QUEST_SELECT:
					if (var == 1)
						return sendQuestDialog(env, 1011);
					return false;
				case SETPRO1:
					if (var == 1) {
						qs.setQuestVar(2);
						qs.chooseReward(1);
						qs.setStatus(QuestStatus.REWARD);
						updateQuestStatus(env);
						removeQuestItem(env, 182203130, player.getInventory().getItemCountByItemId(182203130));
						playQuestMovie(env, 216);
						return sendQuestDialog(env, 6);
					}
					return false;
				case SETPRO2:
					if (var == 1) {
						qs.chooseReward(0);
						qs.setStatus(QuestStatus.REWARD);
						updateQuestStatus(env);
						removeQuestItem(env, 182203130, player.getInventory().getItemCountByItemId(182203130));
						return sendQuestDialog(env, 5);
					}
			}
		} else if (targetId == 700146) {
			switch (env.getDialogActionId()) {
				case USE_OBJECT:
					if (var == 0) {
						playQuestMovie(env, 59);
						return true;
					}
			}
		}
		return false;
	}

	@Override
	public HandlerResult onItemUseEvent(QuestEnv env, Item item) {
		Player player = env.getPlayer();
		int id = item.getItemTemplate().getTemplateId();
		QuestState qs = player.getQuestStateList().getQuestState(questId);

		if (id != 182203130)
			return HandlerResult.UNKNOWN;
		if (qs == null || qs.isStartable())
			sendQuestDialog(env, 4);
		return HandlerResult.SUCCESS;
	}

	@Override
	public void onMovieEndEvent(QuestEnv env, int movieId) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (movieId != 59 || qs == null || qs.getStatus() != QuestStatus.START || qs.getQuestVarById(0) != 0)
			return;
		changeQuestStep(env, 0, 1);
		int playerId = player.getObjectId();
		Npc npc = (Npc) spawn(790009, player.getWorldMapInstance(), 1088.5f, 2371.8f, 258.375f, (byte) 87);
		summonedNpcs.put(playerId, npc);
		npc.getObserveController().addObserver(new DeathObserver(_ -> onNpcLost(playerId, npc)));
		ThreadPoolManager.getInstance().schedule(() -> {
			if (onNpcLost(playerId, npc))
				npc.getController().delete();
		}, 125_000);
	}

	@Override
	public void onLoginEvent(QuestEnv env) {
		Player player = env.getPlayer();
		Npc npc = summonedNpcs.remove(player.getObjectId());
		if (npc != null)
			npc.getController().delete();
		resetProgress(player.getQuestStateList().getQuestState(questId));
	}

	private boolean onNpcLost(int playerId, Npc npc) {
		if (!summonedNpcs.remove(playerId, npc))
			return false;
		Player player = World.getInstance().getPlayer(playerId);
		if (player != null && resetProgress(player.getQuestStateList().getQuestState(questId)))
			updateQuestStatus(new QuestEnv(null, player, questId));
		return true;
	}

	/**
	 * Only the summoned NPC can continue the quest or hand out the reward, so without it the player has to touch the axe again.
	 */
	private boolean resetProgress(QuestState qs) {
		if (qs == null || !qs.isActive() || qs.getQuestVarById(0) == 0 && qs.getStatus() == QuestStatus.START)
			return false;
		qs.setQuestVar(0);
		qs.setRewardGroup(null);
		qs.setBranch(0);
		qs.setStatus(QuestStatus.START);
		return true;
	}
}
