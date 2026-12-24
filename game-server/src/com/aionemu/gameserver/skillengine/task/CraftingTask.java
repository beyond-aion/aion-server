package com.aionemu.gameserver.skillengine.task;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.configs.main.RatesConfig;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.gameobjects.StaticObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.player.Rates;
import com.aionemu.gameserver.model.house.House;
import com.aionemu.gameserver.model.templates.housing.HouseType;
import com.aionemu.gameserver.model.templates.item.ItemTemplate;
import com.aionemu.gameserver.model.templates.recipe.ComboProduct;
import com.aionemu.gameserver.model.templates.recipe.ComponentsData;
import com.aionemu.gameserver.model.templates.recipe.RecipeTemplate;
import com.aionemu.gameserver.network.aion.serverpackets.SM_CRAFT_ANIMATION;
import com.aionemu.gameserver.network.aion.serverpackets.SM_CRAFT_ANIMATION.Animation;
import com.aionemu.gameserver.network.aion.serverpackets.SM_CRAFT_UPDATE;
import com.aionemu.gameserver.network.aion.serverpackets.SM_CRAFT_UPDATE.Action;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.services.craft.CraftService;
import com.aionemu.gameserver.utils.ChatUtil;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.collections.Predicates;

/**
 * @author Mr. Poke, synchro2, Yeats, Birthright
 */
public class CraftingTask extends AbstractCraftTask {

	private static final int MORPH_BAR_DELAY = 3000;
	private static final int COMBO_BAR_INCREASE = 25;
	private static final int MIN_CANCEL_DELAY = 1000;

	private final RecipeTemplate recipeTemplate;
	private final ComponentsData components;
	private final ItemTemplate productTemplate;
	private final int barDelay;
	private final int barSpeed;
	private final int bonus;
	private final long startMillis = System.currentTimeMillis();
	private int critCount;

	public CraftingTask(Player requester, StaticObject responder, RecipeTemplate recipeTemplate, ComponentsData components, int skillLvlDiff,
		int bonus) {
		super(requester, responder, skillLvlDiff, recipeTemplate.getMaxSuccess(), recipeTemplate.getMaxFailure(), getStepMillis(recipeTemplate));
		this.recipeTemplate = recipeTemplate;
		this.components = components;
		this.productTemplate = DataManager.ITEM_DATA.getItemTemplate(recipeTemplate.getProductId());
		this.barDelay = recipeTemplate.isMorph() ? MORPH_BAR_DELAY : BAR_DELAY;
		this.barSpeed = recipeTemplate.isMorph() ? 0 : BAR_SPEED;
		this.bonus = bonus;
	}

	private static int getStepMillis(RecipeTemplate recipeTemplate) {
		// the client only shows a timer of MORPH_BAR_DELAY for morphing, any extra time would be a visible pause between the items of a batch
		return recipeTemplate.isMorph() ? MORPH_BAR_DELAY : BAR_DELAY + BAR_SPEED;
	}

	@Override
	protected void onInteractionStart() {
		sendNewBars(Action.START, productTemplate);
		if (recipeTemplate.isMorph())
			sendInteractionUpdate(); // morphing always succeeds after a single step, so the bars stay empty
		else
			advance();
		broadcastAnimation(recipeTemplate.getSkillId(), Animation.START);
		broadcastAnimation(recipeTemplate.getSkillId(), Animation.LOOP);
	}

	@Override
	protected boolean onInteraction() {
		return recipeTemplate.isMorph() ? onSuccessFinish() : super.onInteraction();
	}

	@Override
	protected boolean onSuccessFinish() {
		if (rollCombo()) {
			startCombo();
			return false;
		}
		finish();
		return true;
	}

	@Override
	protected void onFailureFinish() {
		if (critCount > 0) { // a failed combo only costs the last upgrade
			critCount--;
			finish();
			return;
		}
		CraftService.rewardSkillExp(requester, recipeTemplate, skillLvlDiff, bonus, false);
		CraftService.failCrafting(requester, recipeTemplate, components);
		broadcastAnimation(0, Animation.FAILURE);
		sendUpdate(Action.FAILURE);
		notifyGroup(SM_SYSTEM_MESSAGE.STR_OTHER_combine_FAIL(requester.getName(), getProductLink()));
	}

	/**
	 * Cancels the crafting at the player's request, which is not possible right after the start.
	 */
	public void cancel() {
		if (System.currentTimeMillis() - startMillis >= MIN_CANCEL_DELAY)
			abort();
	}

	@Override
	protected void onInteractionAbort() {
		broadcastAnimation(0, Animation.CANCEL);
		sendUpdate(Action.CANCEL);
	}

	@Override
	protected void onInteractionFinish() {
	}

	private boolean rollCombo() {
		ComboProduct comboProduct = recipeTemplate.getComboProduct(critCount + 1);
		if (comboProduct == null)
			return false;
		float chance = comboProduct.getChance() * Rates.get(requester, RatesConfig.CRAFT_COMBO_RATES);
		House house = requester.getActiveHouse();
		if (house != null && (house.getHouseType() == HouseType.ESTATE || house.getHouseType() == HouseType.PALACE))
			chance += 5;
		return Rnd.chance() < chance;
	}

	private void startCombo() {
		critCount++;
		maxSuccessValue += COMBO_BAR_INCREASE;
		maxFailureValue += COMBO_BAR_INCREASE;
		currentSuccessValue = 0;
		currentFailureValue = 0;
		sendNewBars(Action.COMBO, DataManager.ITEM_DATA.getItemTemplate(recipeTemplate.getProductId(critCount)));
		broadcastAnimation(recipeTemplate.getSkillId(), Animation.COMBO);
		advance();
	}

	private void finish() {
		CraftService.rewardSkillExp(requester, recipeTemplate, skillLvlDiff, bonus, true);
		broadcastAnimation(0, Animation.SUCCESS);
		sendUpdate(Action.SUCCESS);
		CraftService.finishCrafting(requester, recipeTemplate, critCount, skillLvlDiff, responder, bonus);
		notifyGroup(SM_SYSTEM_MESSAGE.STR_OTHER_combine_SUCCESS(requester.getName(), getProductLink()));
	}

	private void sendNewBars(Action action, ItemTemplate product) {
		PacketSendUtility.sendPacket(requester,
			new SM_CRAFT_UPDATE(recipeTemplate.getSkillId(), action, product, maxSuccessValue, maxFailureValue, 0, barDelay));
		notifyGroup(SM_SYSTEM_MESSAGE.STR_OTHER_combine_START(requester.getName(), getProductLink()));
	}

	@Override
	protected void sendInteractionUpdate() {
		sendUpdate(craftType == CraftType.CRIT_BLUE ? Action.BLUE_CRIT : Action.PROGRESS);
	}

	private void sendUpdate(Action action) {
		PacketSendUtility.sendPacket(requester,
			new SM_CRAFT_UPDATE(recipeTemplate.getSkillId(), action, productTemplate, currentSuccessValue, currentFailureValue, barSpeed, barDelay));
	}

	private void broadcastAnimation(int skillId, Animation animation) {
		int targetObjectId = recipeTemplate.isMorph() ? 0 : responder.getObjectId();
		PacketSendUtility.broadcastPacket(requester, new SM_CRAFT_ANIMATION(requester.getObjectId(), targetObjectId, skillId, animation), true);
	}

	private void notifyGroup(SM_SYSTEM_MESSAGE message) {
		var group = requester.getCurrentGroup();
		if (group != null)
			group.sendPacket(Predicates.Players.allExcept(requester), message);
	}

	private String getProductLink() {
		return ChatUtil.itemName(recipeTemplate.getProductId(critCount), requester.getName());
	}

	@Override
	protected int getPurpleCritRoll() {
		return 0; // a purple crit of crafting is the combo that starts over with a better product
	}

	@Override
	protected int getMinFailureStep() {
		return 0;
	}
}
