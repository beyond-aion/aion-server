package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.TransformModel;
import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * @author Sweetkr, xTz, kecimis
 */
public class SM_TRANSFORM extends SharedServerPacket {

	private final Creature creature;

	public SM_TRANSFORM(Creature creature) {
		this.creature = creature;
	}

	@Override
	protected void writeImpl() {
		writeD(creature.getObjectId());
		TransformModel model = creature.getTransformModel();
		// Read one complete form, even if another thread is applying a new one.
		synchronized (model) {
			writeD(model.getModelId());
			writeH(creature.getState());
			writeF(creature.getObjectTemplate().getBoundRadius().getMaxOfFrontAndSide());
			writeF(creature.getObjectTemplate().getBoundRadius().getUpper());
			writeC(model.cantUseSkills() ? 1 : 0);
			writeD(model.getType().getId());
			writeC(model.cantFly() ? 1 : 0);
			writeC(model.cantUseItems() ? 1 : 0);
			writeC(model.cantAttack() ? 1 : 0);
			writeC(model.cantJump() ? 1 : 0);
			writeC(model.cantRecall() ? 1 : 0);
			writeC(model.cantMove() ? 1 : 0);
			writeD(model.getPanelId()); // display panel
		}
	}
}
