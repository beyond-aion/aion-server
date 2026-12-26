package quest.theobomos;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.model.DialogPage;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.serverpackets.SM_QUEST_ACTION.AbandonReason;
import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.services.QuestService;
import com.aionemu.gameserver.services.item.ItemService;

/**
 * @author Wakizashi, vlog
 */
public class _3074DangerousProbability extends AbstractQuestHandler {

	private static final int NAGRUNERK = 798193;
	private static final int ANGELS_EYE = 186000037, REWARD_COIN = 186000005, BROKEN_COIN = 182005367;
	private static final int[] KINAH_BETS = { 1000, 5000, 25000 };
	private static final int[][] REWARD_CHANCES = { // in percent, by number of coins (0 = Broken Coin)
		{ 25, 20, 15, 15, 10, 10, 5 },
		{ 5, 5, 40, 20, 20, 10 },
		{ 0, 0, 0, 20, 40, 30, 10 } };

	public _3074DangerousProbability() {
		super(3074);
	}

	@Override
	public void register() {
		qe.registerQuestNpc(NAGRUNERK).addOnQuestStart(questId);
		qe.registerQuestNpc(NAGRUNERK).addOnTalkEvent(questId);
	}

	@Override
	public boolean onDialogEvent(QuestEnv env) {
		if (env.getTargetId() != NAGRUNERK)
			return false;
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		int dialogActionId = env.getDialogActionId();

		if (qs == null || qs.isStartable()) {
			switch (dialogActionId) {
				case EXCHANGE_COIN:
					return QuestService.startQuest(env) ? sendQuestDialog(env, 1011) : sendQuestSelectionDialog(env);
				case FINISH_DIALOG:
					return sendQuestSelectionDialog(env);
			}
		} else if (qs.getStatus() == QuestStatus.START) {
			switch (dialogActionId) {
				case EXCHANGE_COIN:
					return sendQuestDialog(env, 1011);
				case SELECT1:
					return selectBet(env, qs, 0);
				case SELECT2:
					return selectBet(env, qs, 1);
				case SELECT3:
					return selectBet(env, qs, 2);
				case FINISH_DIALOG:
					return sendQuestSelectionDialog(env);
			}
		} else if (qs.getStatus() == QuestStatus.REWARD) {
			Integer bet = qs.getRewardGroup();
			if (dialogActionId != SELECTED_QUEST_NOREWARD || bet == null) {
				QuestService.abandonQuest(player, questId, AbandonReason.REMOVED_BY_QUEST);
				return false;
			}
			if (!canPay(player, bet))
				return refuseBet(env);
			if (!QuestService.finishQuest(env) || !player.getInventory().tryDecreaseKinah(KINAH_BETS[bet]) || !removeQuestItem(env, ANGELS_EYE, 1))
				return closeDialogWindow(env);
			addReward(player, bet);
			return sendQuestDialog(env, 1008);
		}
		return false;
	}

	private boolean selectBet(QuestEnv env, QuestState qs, int bet) {
		if (!hasAngelsEye(env.getPlayer())) // kinah is only checked when paying
			return refuseBet(env);
		qs.setRewardGroup(bet);
		changeQuestStep(env, 0, 0, true);
		return sendQuestDialog(env, DialogPage.getRewardPageByIndex(bet).id());
	}

	private void addReward(Player player, int bet) {
		int roll = Rnd.get(1, 100), coins = 0;
		while ((roll -= REWARD_CHANCES[bet][coins]) > 0)
			coins++;
		if (coins == 0)
			ItemService.addItem(player, BROKEN_COIN, 1);
		else
			ItemService.addItem(player, REWARD_COIN, coins);
	}

	private boolean canPay(Player player, int bet) {
		return player.getInventory().getKinah() >= KINAH_BETS[bet] && hasAngelsEye(player);
	}

	private boolean hasAngelsEye(Player player) {
		return player.getInventory().getItemCountByItemId(ANGELS_EYE) >= 1;
	}

	private boolean refuseBet(QuestEnv env) {
		QuestService.abandonQuest(env.getPlayer(), questId, AbandonReason.REMOVED_BY_QUEST);
		return sendQuestDialog(env, 1009);
	}
}
