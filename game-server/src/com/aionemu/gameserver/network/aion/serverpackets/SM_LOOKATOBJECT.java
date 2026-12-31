package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * @author alexa026
 */
public class SM_LOOKATOBJECT extends SharedServerPacket {

	private final int objectId;
	private final int targetObjectId;
	private final int heading;

	public SM_LOOKATOBJECT(VisibleObject visibleObject) {
		objectId = visibleObject.getObjectId();
		VisibleObject target = visibleObject.getTarget();
		targetObjectId = target == null ? 0 : target.getObjectId();
		heading = visibleObject.getHeading();
	}

	@Override
	protected void writeImpl() {
		writeD(objectId);
		writeD(targetObjectId);
		writeC(heading);
	}
}
