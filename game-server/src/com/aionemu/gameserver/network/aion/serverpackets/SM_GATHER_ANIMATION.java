package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.AionServerPacket;

/**
 * Shows the gathering animation of a player to everyone around.
 * 
 * @author orz, Yeats
 */
public class SM_GATHER_ANIMATION extends AionServerPacket {

	private final int playerObjectId;
	private final int gatherableObjectId;
	private final Animation animation;

	public SM_GATHER_ANIMATION(int playerObjectId, int gatherableObjectId, Animation animation) {
		this.playerObjectId = playerObjectId;
		this.gatherableObjectId = gatherableObjectId;
		this.animation = animation;
	}

	@Override
	protected void writeImpl(AionConnection con) {
		writeD(playerObjectId);
		writeD(gatherableObjectId);
		writeH(0); // skillId, not used by the client
		writeC(animation.id);
	}

	public enum Animation {

		START(0),
		LOOP(1),
		SUCCESS(2),
		FAILURE(3),
		CANCEL(4);

		private final int id;

		Animation(int id) {
			this.id = id;
		}
	}
}
