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
	private final int action;
	private final int itemId;
	private final int success;
	private final int failure;
	private final int executionSpeed;
	private final int delay;
	private final int msgId;
	private final String l10n;

	public SM_GATHER_UPDATE(Player player, GatherableTemplate template, Material material, int success, int failure, int action, int executionSpeed,
		int delay) {
		this.skillId = template.getHarvestSkill();
		this.action = action;
		this.itemId = material.getItemId();
		this.success = success;
		this.failure = failure;
		this.executionSpeed = executionSpeed;
		this.delay = delay;
		boolean isBeginner = player.getLevel() < 10;
		this.msgId = switch (action) {
			case 0 -> isBeginner ? 1330011 : 1330077; // start, success and failure are the bar sizes
			case 5 -> isBeginner ? 1330026 : 1330080; // canceled
			case 7 -> isBeginner ? 1330021 : 1330079; // failure
			default -> 0; // 1 = regular step, 2 = blue crit, 3 = purple crit, 6 = success (the client announces the item from the inventory update)
		};
		this.l10n = action == 0 || action == 7 ? material.getL10n() : null;
	}

	/**
	 * Tells the client that the gathering could not be started, makes it deselect the targeted gatherable.
	 */
	public SM_GATHER_UPDATE() {
		this.skillId = 0;
		this.action = 8;
		this.itemId = 0;
		this.success = 0;
		this.failure = 0;
		this.executionSpeed = 0;
		this.delay = 0;
		this.msgId = 0;
		this.l10n = null;
	}

	@Override
	protected void writeImpl(AionConnection con) {
		writeH(skillId);
		writeC(action);
		writeD(itemId);
		writeD(success);
		writeD(failure);
		writeD(executionSpeed);
		writeD(delay);
		writeD(msgId);
		writeS(l10n);
	}
}
