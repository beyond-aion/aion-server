package quest.heiron;

import static com.aionemu.gameserver.model.DialogAction.*;
import static com.aionemu.gameserver.model.items.ItemUseAnimation.*;

import com.aionemu.gameserver.model.animations.TeleportAnimation;
import com.aionemu.gameserver.model.gameobjects.Item;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.serverpackets.SM_QUEST_ACTION.AbandonReason;
import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.handlers.HandlerResult;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.services.QuestService;
import com.aionemu.gameserver.services.instance.InstanceService;
import com.aionemu.gameserver.services.teleport.TeleportService;
import com.aionemu.gameserver.skillengine.SkillEngine;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.world.WorldMapInstance;
import com.aionemu.gameserver.world.WorldMapType;

/**
 * @author kecimis
 */
public class _3200PriceOfGoodwill extends AbstractQuestHandler {

	private final static int[] npc_ids = { 204658, 798332, 700522, 279006, 798322 };

	/*
	 * 204658 - Roikinerk 798332 - Haorunerk 700522 - Haorunerks Bag 279006 - Garkbinerk 798322 - Kuruminerk
	 */

	public _3200PriceOfGoodwill() {
		super(3200);
	}

	@Override
	public void register() {
		qe.registerQuestNpc(204658).addOnQuestStart(questId); // Roikinerk
		qe.registerQuestItem(182209082, questId);// Teleport Scroll
		qe.registerOnEnterWorld(questId);
		for (int npc_id : npc_ids)
			qe.registerQuestNpc(npc_id).addOnTalkEvent(questId);
	}

	@Override
	public boolean onDialogEvent(final QuestEnv env) {
		final Player player = env.getPlayer();
		final QuestState qs = player.getQuestStateList().getQuestState(questId);

		int targetId = 0;
		if (env.getVisibleObject() instanceof Npc)
			targetId = ((Npc) env.getVisibleObject()).getNpcId();

		if (qs == null || qs.isStartable()) {
			if (targetId == 204658)// Roikinerk
			{
				if (env.getDialogActionId() == QUEST_SELECT)
					return sendQuestDialog(env, 4762);
				else
					return sendQuestStartDialog(env);

			}
			return false;
		}

		int var = qs.getQuestVarById(0);

		if (qs.getStatus() == QuestStatus.REWARD) {
			if (targetId == 798322)// Kuruminerk
			{
				if (env.getDialogActionId() == USE_OBJECT)
					return sendQuestDialog(env, 10002);
				else if (env.getDialogActionId() == SELECT_QUEST_REWARD)
					return sendQuestDialog(env, 5);
				else
					return sendQuestEndDialog(env);
			}
			return false;
		} else if (qs.getStatus() == QuestStatus.START) {
			if (targetId == 204658 && var == 0) { // Roikinerk
				switch (env.getDialogActionId()) {
					case QUEST_SELECT:
						return sendQuestDialog(env, 1003);
					case SETPRO1:
						WorldMapInstance steelRake = InstanceService.getNextAvailableInstance(WorldMapType.STEEL_RAKE.getId(), player);
						Npc haorunerksCorpse = steelRake.getNpc(798333);
						spawn(798332, steelRake, haorunerksCorpse.getX(), haorunerksCorpse.getY(), haorunerksCorpse.getZ(), (byte) 30);
						haorunerksCorpse.getController().delete();
						TeleportService.teleportTo(player, steelRake, 403.55f, 508.11f, 885.77f, player.getHeading(), TeleportAnimation.FADE_OUT_BEAM);
						qs.setTemporaryQuestVar(1);
						updateQuestStatus(env);
						return defaultCloseDialog(env, 1, 1);
				}
			} else if (targetId == 798332 && var == 1) { // Haorunerk
				switch (env.getDialogActionId()) {
					case QUEST_SELECT:
						return sendQuestDialog(env, 1352);
					case SELECT2_1:
						playQuestMovie(env, 431);
						break;
					case SETPRO2:
						qs.setTemporaryQuestVar(2);
						updateQuestStatus(env);
						return defaultCloseDialog(env, 2, 2);
				}
			} else if (targetId == 700522 && var == 2) { // Haorunerks Bag, loc: 401.24 503.19 885.76 119
				ThreadPoolManager.getInstance().schedule(new Runnable() {

					@Override
					public void run() {
						updateQuestStatus(env);
					}
				}, 3000);
				return true;
			} else if (targetId == 279006 && var == 3) { // Garkbinerk
				switch (env.getDialogActionId()) {
					case QUEST_SELECT:
						return sendQuestDialog(env, 2034);
					case SET_SUCCEED:
						return defaultCloseDialog(env, 3, 3, true, false);

				}
			}
		}
		return false;
	}

	@Override
	public HandlerResult onItemUseEvent(final QuestEnv env, Item item) {
		final Player player = env.getPlayer();
		final int id = item.getItemTemplate().getTemplateId();
		final QuestState qs = player.getQuestStateList().getQuestState(questId);

		if (id != 182209082 || qs == null || qs.getStatus() != QuestStatus.START || qs.getQuestVars().getQuestVars() != 2)
			return HandlerResult.UNKNOWN;

		removeQuestItem(env, 182209082, 1);
		qs.setQuestVar(3);
		updateQuestStatus(env);
		SkillEngine.getInstance().applyEffectDirectly(18600, player, player); // Haorunerk's Protection
		TeleportService.teleportTo(player, 400010000, 3338, 2441, 2763.7334f, (byte) 0, TeleportAnimation.FADE_OUT_BEAM);
		return HandlerResult.SUCCESS;
	}

	@Override
	public void onAbandonEvent(QuestEnv env) {
		if (env.getPlayer().getWorldId() == WorldMapType.STEEL_RAKE.getId())
			InstanceService.moveToExitPoint(env.getPlayer());
	}

	@Override
	public boolean onEnterWorldEvent(QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs == null || qs.getStatus() != QuestStatus.START || player.getWorldId() == WorldMapType.STEEL_RAKE.getId())
			return false;
		// only the teleport scroll leads out of the ship with the quest going on
		int var = qs.getQuestVarById(0);
		return (var == 1 || var == 2) && QuestService.abandonQuest(player, questId, AbandonReason.REMOVED_BY_QUEST);
	}
}
