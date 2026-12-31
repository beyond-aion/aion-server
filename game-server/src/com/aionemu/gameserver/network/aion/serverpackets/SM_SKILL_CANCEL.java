package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * @author Sweetkr
 */
public class SM_SKILL_CANCEL extends SharedServerPacket {

	private Creature creature;
	private int skillId;

	public SM_SKILL_CANCEL(Creature creature, int skillId) {
		this.creature = creature;
		this.skillId = skillId;
	}

	@Override
	protected void writeImpl() {
		writeD(creature.getObjectId());
		writeH(skillId);
	}
}
