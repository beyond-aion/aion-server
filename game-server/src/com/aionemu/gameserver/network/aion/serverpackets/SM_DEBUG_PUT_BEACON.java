package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.AionServerPacket;

/**
 * Spawns or removes client-side debugging beacons ({@code Objects/items/ball01.cgf}).
 * <ul>
 * <li>{@code scale >= 0}: spawns a beacon at {@code (x, y, z)} with the given scale multiplier and pushes it onto the client's beacon queue.</li>
 * <li>{@code scale == -99} ({@link #CLEAR_ALL}): removes all active beacons.</li>
 * <li>Any other {@code scale < 0} ({@link #REMOVE_OLDEST}): removes the oldest beacon from the queue (unsafe if the queue is empty).</li>
 * </ul>
 */
public class SM_DEBUG_PUT_BEACON extends AionServerPacket {

	public static final float CLEAR_ALL = -99f;
	public static final float REMOVE_OLDEST = -1f;

	private final float x;
	private final float y;
	private final float z;
	private final float scale;

	public SM_DEBUG_PUT_BEACON(float x, float y, float z, float scale) {
		this.x = x;
		this.y = y;
		this.z = z;
		this.scale = scale;
	}

	public static SM_DEBUG_PUT_BEACON clearAll() {
		return new SM_DEBUG_PUT_BEACON(0, 0, 0, CLEAR_ALL);
	}

	public static SM_DEBUG_PUT_BEACON removeOldest() {
		return new SM_DEBUG_PUT_BEACON(0, 0, 0, REMOVE_OLDEST);
	}

	@Override
	protected void writeImpl(AionConnection con) {
		writeF(x);
		writeF(y);
		writeF(z);
		writeF(scale);
		writeD(0x00FFFFFF); // color, not supported by the static mesh the client renders (Objects/items/ball01.cgf)
	}
}
