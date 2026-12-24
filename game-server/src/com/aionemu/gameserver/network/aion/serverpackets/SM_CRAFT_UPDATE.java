package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.model.templates.item.ItemTemplate;
import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.AionServerPacket;

/**
 * Updates the crafting window of the player: the success and failure bar and the result.
 * 
 * @author Mr. Poke, Yeats
 */
public class SM_CRAFT_UPDATE extends AionServerPacket {

	private final int skillId;
	private final Action action;
	private final int itemId;
	private final int successValue;
	private final int failureValue;
	private final int barSpeed;
	private final int barDelay;
	private final String itemNameL10n;

	/**
	 * @param item
	 *          the product of the recipe
	 * @param successValue
	 *          progress of the success bar, or its size if the action is {@link Action#START} or {@link Action#COMBO}
	 * @param failureValue
	 *          progress of the failure bar, or its size if the action is {@link Action#START} or {@link Action#COMBO}
	 * @param barSpeed
	 *          time in milliseconds the bars take to move to their new values
	 * @param barDelay
	 *          time in milliseconds before the bars start to move
	 */
	public SM_CRAFT_UPDATE(int skillId, Action action, ItemTemplate item, int successValue, int failureValue, int barSpeed, int barDelay) {
		this.skillId = skillId;
		this.action = action;
		this.itemId = item.getTemplateId();
		this.successValue = successValue;
		this.failureValue = failureValue;
		this.barSpeed = barSpeed;
		this.barDelay = barDelay;
		this.itemNameL10n = action.showsItemName ? item.getL10n() : null;
	}

	/**
	 * Tells the client that the crafting could not be started.
	 */
	public SM_CRAFT_UPDATE(int skillId) {
		this.skillId = skillId;
		this.action = Action.CANCEL;
		this.itemId = 0;
		this.successValue = 0;
		this.failureValue = 0;
		this.barSpeed = 0;
		this.barDelay = 0;
		this.itemNameL10n = null;
	}

	@Override
	protected void writeImpl(AionConnection con) {
		writeH(skillId);
		writeC(action.id);
		writeD(itemId);
		writeD(successValue);
		writeD(failureValue);
		writeD(barSpeed);
		writeD(barDelay);
		writeD(action.msgId);
		writeS(itemNameL10n);
	}

	public enum Action {

		START(0, 1330048, true),
		PROGRESS(1, 0, false),
		BLUE_CRIT(2, 0, false),
		COMBO(3, 1330048, true), // starts over with empty bars and a better product
		CANCEL(4, 1330051, false),
		SUCCESS(5, 0, false), // the client announces the product from the inventory update
		FAILURE(6, 1330050, true);

		private final int id;
		private final int msgId;
		private final boolean showsItemName;

		Action(int id, int msgId, boolean showsItemName) {
			this.id = id;
			this.msgId = msgId;
			this.showsItemName = showsItemName;
		}
	}
}
