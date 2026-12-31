package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * @author Sweetkr
 */
public class SM_MANTRA_EFFECT extends SharedServerPacket {

	private final int effectorId;
	private final int subEffectId;

	public SM_MANTRA_EFFECT(Creature effector, int subEffectId) {
		effectorId = effector.getObjectId();
		this.subEffectId = subEffectId;
	}

	@Override
	protected void writeImpl() {
		writeD(0x00);// unk
		writeD(effectorId);
		writeH(subEffectId);
	}
}
