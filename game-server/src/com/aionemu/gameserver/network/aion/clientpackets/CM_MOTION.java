package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.player.motion.MotionType;
import com.aionemu.gameserver.network.aion.AionClientPacket;

/**
 * @author MrPoke
 */
public class CM_MOTION extends AionClientPacket {

	/** The only request the client sends, other values are ignored. */
	private static final int ACTIVATE = 4;

	private int request;
	private int motionId;
	private MotionType motionType;

	@Override
	protected void readImpl() {
		request = readUC();
		motionId = readUH();
		motionType = MotionType.getById(readUC());
	}

	@Override
	protected void runImpl() {
		if (request != ACTIVATE || motionType == null)
			return;
		Player player = getConnection().getActivePlayer();
		player.getMotions().setActive(motionId, motionType);
	}
}
