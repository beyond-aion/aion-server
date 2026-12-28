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
		TransformModel.Snapshot form = creature.getTransformModel().snapshot();
		writeD(form.modelId());
		writeH(creature.getState());
		writeF(creature.getObjectTemplate().getBoundRadius().getMaxOfFrontAndSide());
		writeF(creature.getObjectTemplate().getBoundRadius().getUpper());
		writeC(form.cantUseSkills() ? 1 : 0);
		writeD(form.type().getId());
		writeC(form.cantFly() ? 1 : 0);
		writeC(form.cantUseItems() ? 1 : 0);
		writeC(form.cantAttack() ? 1 : 0);
		writeC(form.cantJump() ? 1 : 0);
		writeC(form.cantRecall() ? 1 : 0);
		writeC(form.cantMove() ? 1 : 0);
		writeD(form.panelId()); // display panel
	}
}
