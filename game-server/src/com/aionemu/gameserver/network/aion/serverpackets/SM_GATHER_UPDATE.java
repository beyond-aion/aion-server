package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.templates.gather.GatherableTemplate;
import com.aionemu.gameserver.model.templates.gather.Material;
import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.AionServerPacket;

/**
 * This packet updates the players current gathering status / progress.
 * 
 * @author ATracer, orz, Yeats, Neon
 */
public class SM_GATHER_UPDATE extends AionServerPacket {

	private final int skillId;
	private final Action action;
	private final int itemId;
	private final int successValue;
	private final int failureValue;
	private final int barSpeed;
	private final int barDelay;
	private final int msgId;
	private final String itemNameL10n;

	/**
	 * @param successValue
	 *          progress of the success bar, or its size if the action is {@link Action#START}
	 * @param failureValue
	 *          progress of the failure bar, or its size if the action is {@link Action#START}
	 * @param barSpeed
	 *          time in milliseconds the bars take to move to their new values
	 * @param barDelay
	 *          time in milliseconds before the bars start to move
	 */
	public SM_GATHER_UPDATE(Player player, GatherableTemplate template, Action action, Material material, int successValue, int failureValue,
		int barSpeed, int barDelay) {
		this.skillId = template.getHarvestSkill();
		this.action = action;
		this.itemId = material.getItemId();
		this.successValue = successValue;
		this.failureValue = failureValue;
		this.barSpeed = barSpeed;
		this.barDelay = barDelay;
		this.msgId = player.getLevel() < 10 ? action.beginnerMsgId : action.msgId;
		this.itemNameL10n = action.showsItemName ? material.getL10n() : null;
	}

	/**
	 * Tells the client that the gathering could not be started, makes it deselect the targeted gatherable.
	 */
	public SM_GATHER_UPDATE() {
		this.skillId = 0;
		this.action = Action.REFUSE;
		this.itemId = 0;
		this.successValue = 0;
		this.failureValue = 0;
		this.barSpeed = 0;
		this.barDelay = 0;
		this.msgId = 0;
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
		writeD(msgId);
		writeS(itemNameL10n);
	}

	public enum Action {

		START(0, 1330011, 1330077, true),
		PROGRESS(1, 0, 0, false),
		BLUE_CRIT(2, 0, 0, false),
		PURPLE_CRIT(3, 0, 0, false),
		CANCEL(5, 1330026, 1330080, false),
		SUCCESS(6, 0, 0, false), // the client announces the item from the inventory update
		FAILURE(7, 1330021, 1330079, true),
		REFUSE(8, 0, 0, false);

		private final int id;
		private final int beginnerMsgId;
		private final int msgId;
		private final boolean showsItemName;

		Action(int id, int beginnerMsgId, int msgId, boolean showsItemName) {
			this.id = id;
			this.beginnerMsgId = beginnerMsgId;
			this.msgId = msgId;
			this.showsItemName = showsItemName;
		}
	}
}
