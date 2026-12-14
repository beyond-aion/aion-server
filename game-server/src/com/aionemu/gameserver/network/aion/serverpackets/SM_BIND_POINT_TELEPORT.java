package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.model.actions.HotspotAction;
import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.AionServerPacket;

/**
 * @author ginho1
 */
public class SM_BIND_POINT_TELEPORT extends AionServerPacket {

	private final HotspotAction action;
	private final int playerId;
	private final int locId;
	private final int cooldown;

	private SM_BIND_POINT_TELEPORT(HotspotAction action, int playerId, int locId, int cooldown) {
		this.action = action;
		this.playerId = playerId;
		this.locId = locId;
		this.cooldown = cooldown;
	}

	public static SM_BIND_POINT_TELEPORT cooldown(int seconds) {
		return new SM_BIND_POINT_TELEPORT(HotspotAction.COOLDOWN, 0, 0, seconds);
	}

	public static SM_BIND_POINT_TELEPORT start(int playerId, int locId) {
		return new SM_BIND_POINT_TELEPORT(HotspotAction.START, playerId, locId, 0);
	}

	public static SM_BIND_POINT_TELEPORT cancel(int playerId) {
		return new SM_BIND_POINT_TELEPORT(HotspotAction.CANCEL, playerId, 0, 0);
	}

	public static SM_BIND_POINT_TELEPORT complete(int playerId, int locId, int seconds) {
		return new SM_BIND_POINT_TELEPORT(HotspotAction.COMPLETE, playerId, locId, seconds);
	}

	@Override
	protected void writeImpl(AionConnection con) {
		writeC(action.getId());
		switch (action) {
			case COOLDOWN -> writeD(cooldown);
			case START -> {
				writeD(playerId);
				writeD(locId);
			}
			case CANCEL -> writeD(playerId);
			case COMPLETE -> {
				writeD(playerId);
				writeD(locId);
				writeD(cooldown);
			}
		}
	}
}
