package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * @author Cheatkiller
 */
public class SM_RIDE_ROBOT extends SharedServerPacket {

	private int robotId;
	private int objectId;

	public SM_RIDE_ROBOT(Player player) {
		this(player, player.getRobotId());
	}

	public SM_RIDE_ROBOT(Player player, int robotId) {
		this.objectId = player.getObjectId();
		this.robotId = robotId;
	}

	@Override
	protected void writeImpl() {
		writeD(objectId);
		writeD(robotId);
	}
}
