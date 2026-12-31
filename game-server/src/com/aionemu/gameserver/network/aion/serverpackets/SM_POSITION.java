package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * Instantly moves the object to the given position and cancels movement on client side if it is a player.
 * 
 * @author Sweetkr
 */
public class SM_POSITION extends SharedServerPacket {

	private final int objectId;
	private final float x, y, z;
	private final byte heading;

	public SM_POSITION(VisibleObject object) {
		objectId = object.getObjectId();
		x = object.getX();
		y = object.getY();
		z = object.getZ();
		heading = object.getHeading();
	}

	@Override
	protected void writeImpl() {
		writeD(objectId);
		writeF(x);
		writeF(y);
		writeF(z);
		writeC(heading);
	}
}
