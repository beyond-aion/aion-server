package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.AionServerPacket;

/**
 * Shows the crafting animation of a player to everyone around.
 * 
 * @author Mr. Poke
 */
public class SM_CRAFT_ANIMATION extends AionServerPacket {

	private final int playerObjectId;
	private final int toolObjectId;
	private final int skillId;
	private final Animation animation;

	/**
	 * @param toolObjectId
	 *          the crafting station, 0 for morphing
	 * @param skillId
	 *          the crafting skill, 0 if the animation ends
	 */
	public SM_CRAFT_ANIMATION(int playerObjectId, int toolObjectId, int skillId, Animation animation) {
		this.playerObjectId = playerObjectId;
		this.toolObjectId = toolObjectId;
		this.skillId = skillId;
		this.animation = animation;
	}

	@Override
	protected void writeImpl(AionConnection con) {
		writeD(playerObjectId);
		writeD(toolObjectId);
		writeH(skillId);
		writeC(animation.id);
	}

	public enum Animation {

		START(0),
		LOOP(1),
		SUCCESS(2),
		FAILURE(3),
		CANCEL(4),
		COMBO(5);

		private final int id;

		Animation(int id) {
			this.id = id;
		}
	}
}
