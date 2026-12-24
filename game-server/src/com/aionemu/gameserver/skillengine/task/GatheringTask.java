package com.aionemu.gameserver.skillengine.task;

import static com.aionemu.gameserver.controllers.observer.ObserverType.*;

import java.util.Map;

import com.aionemu.gameserver.controllers.observer.ActionObserver;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Gatherable;
import com.aionemu.gameserver.model.gameobjects.Item;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.player.Rates;
import com.aionemu.gameserver.model.templates.gather.GatherableTemplate;
import com.aionemu.gameserver.model.templates.gather.Material;
import com.aionemu.gameserver.network.aion.serverpackets.SM_GATHER_ANIMATION;
import com.aionemu.gameserver.network.aion.serverpackets.SM_GATHER_ANIMATION.Animation;
import com.aionemu.gameserver.network.aion.serverpackets.SM_GATHER_UPDATE;
import com.aionemu.gameserver.network.aion.serverpackets.SM_GATHER_UPDATE.Action;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.services.item.ItemService;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.skillengine.model.Skill;
import com.aionemu.gameserver.utils.ChatUtil;
import com.aionemu.gameserver.utils.PacketSendUtility;

/**
 * @author ATracer, Yeats, Birthright
 */
public class GatheringTask extends AbstractCraftTask {

	private static final int PURPLE_CRIT_ROLL = 6;

	private final GatherableTemplate template;
	private final ActionObserver gathererObserver;
	private final Material material;

	public GatheringTask(Player requester, Gatherable gatherable, Material material, int skillLvlDiff) {
		super(requester, gatherable, skillLvlDiff, material.getMaxSuccess(), material.getMaxFailure(), BAR_DELAY + BAR_SPEED);
		this.template = gatherable.getObjectTemplate();
		this.gathererObserver = createGathererObserver();
		this.material = material;
	}

	@Override
	protected void onInteractionStart() {
		requester.getObserveController().attach(gathererObserver);
		sendUpdate(Action.START, maxSuccessValue, maxFailureValue, 0);
		advance();
		broadcastAnimation(Animation.START);
		broadcastAnimation(Animation.LOOP);
	}

	@Override
	protected void onInteractionAbort() {
		broadcastAnimation(Animation.CANCEL);
		sendUpdate(Action.CANCEL);
	}

	@Override
	protected void onInteractionFinish() {
		requester.getObserveController().removeObserver(gathererObserver);
		((Gatherable) responder).getController().completeInteraction();
	}

	@Override
	protected void onFailureFinish() {
		((Gatherable) responder).getController().rewardSkillExp(requester, skillLvlDiff, false);
		showFailure();
	}

	private void showFailure() {
		broadcastAnimation(Animation.FAILURE);
		sendUpdate(Action.FAILURE);
	}

	@Override
	protected boolean onSuccessFinish() {
		// must come first, the player could have given the item away since the start
		if (template.getEraseValue() > 0
			&& !requester.getInventory().decreaseByItemIds(requester, Map.of(template.getRequiredItemId(), template.getEraseValue()))) {
			PacketSendUtility.sendPacket(requester,
				SM_SYSTEM_MESSAGE.STR_MSG_CANT_GATHERING_B_ITEM_CHECK(ChatUtil.l10n(template.getRequiredItemNameId())));
			showFailure();
			return true;
		}
		((Gatherable) responder).getController().rewardSkillExp(requester, skillLvlDiff, true);
		broadcastAnimation(Animation.SUCCESS);
		sendUpdate(Action.SUCCESS);
		((Gatherable) responder).getController().rewardExp(requester, skillLvlDiff);
		ItemService.addItem(requester, material.getItemId(), Rates.GATHERING_COUNT.calcResult(requester, 1));
		requester.getPosition().getWorldMapInstance().getInstanceHandler().onGather(requester, (Gatherable) responder);
		return true;
	}

	@Override
	protected void sendInteractionUpdate() {
		sendUpdate(switch (craftType) {
			case NORMAL -> Action.PROGRESS;
			case CRIT_BLUE -> Action.BLUE_CRIT;
			case CRIT_PURPLE -> Action.PURPLE_CRIT;
		});
	}

	private void sendUpdate(Action action) {
		sendUpdate(action, currentSuccessValue, currentFailureValue, BAR_SPEED);
	}

	private void sendUpdate(Action action, int successValue, int failureValue, int barSpeed) {
		PacketSendUtility.sendPacket(requester,
			new SM_GATHER_UPDATE(requester, template, action, material, successValue, failureValue, barSpeed, BAR_DELAY));
	}

	private void broadcastAnimation(Animation animation) {
		PacketSendUtility.broadcastPacket(requester, new SM_GATHER_ANIMATION(requester.getObjectId(), responder.getObjectId(), animation), true);
	}

	@Override
	protected int getPurpleCritRoll() {
		return PURPLE_CRIT_ROLL;
	}

	@Override
	protected int getMinFailureStep() {
		return 1;
	}

	public int getGathererId() {
		return requester.getObjectId();
	}

	private ActionObserver createGathererObserver() {
		return new ActionObserver(STARTSKILLCAST, ITEMUSE, ATTACK, ATTACKED, MOVE, DOT_ATTACKED, DEATH) {
			@Override
			public void startSkillCast(Skill skill) {
				abort();
			}

			@Override
			public void itemused(Item item) {
				abort();
			}

			@Override
			public void attack(Creature creature, int skillId) {
				abort();
			}

			@Override
			public void attacked(Creature creature, int skillId) {
				abort();
			}

			@Override
			public void moved() {
				abort();
			}

			@Override
			public void dotattacked(Creature creature, Effect dotEffect) {
				abort();
			}

			@Override
			public void died(Creature lastAttacker) {
				abort();
			}
		};
	}
}
