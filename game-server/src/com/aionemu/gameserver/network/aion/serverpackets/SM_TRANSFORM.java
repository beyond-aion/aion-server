package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.TransformModel;
import com.aionemu.gameserver.model.templates.BoundRadius;
import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * @author Sweetkr, xTz, kecimis
 */
public class SM_TRANSFORM extends SharedServerPacket {

	private final int objectId;
	private final int state;
	private final BoundRadius boundRadius;
	private final TransformModel.Snapshot form;

	public SM_TRANSFORM(Creature creature) {
		objectId = creature.getObjectId();
		state = creature.getState();
		boundRadius = creature.getObjectTemplate().getBoundRadius();
		form = creature.getTransformModel().snapshot();
	}

	@Override
	protected void writeImpl() {
		writeD(objectId);
		writeD(form.modelId());
		writeH(state);
		writeF(boundRadius.getMaxOfFrontAndSide());
		writeF(boundRadius.getUpper());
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
