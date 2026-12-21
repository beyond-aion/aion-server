package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.animations.TeleportAnimation;
import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.AionServerPacket;
import com.aionemu.gameserver.world.World;
import com.aionemu.gameserver.world.WorldMap;
import com.aionemu.gameserver.world.WorldMapInstance;

/**
 * This packet is used to teleport player and port animation
 * 
 * @author Luno, orz, xTz
 */
public class SM_TELEPORT_LOC extends AionServerPacket {

	private final byte portAnimation;
	private final int mapId;
	private final int instanceId;
	private final float x, y, z;
	private final byte heading;
	private final boolean isInstance;

	public SM_TELEPORT_LOC(int mapId, int instanceId, float x, float y, float z, byte heading, TeleportAnimation portAnimation) {
		this.isInstance = DataManager.WORLD_MAPS_DATA.getTemplate(mapId).isInstance();
		this.instanceId = instanceId;
		this.mapId = mapId;
		this.x = x;
		this.y = y;
		this.z = z;
		this.heading = heading;
		this.portAnimation = portAnimation.getId();
	}

	@Override
	protected void writeImpl(AionConnection con) {
		writeC(portAnimation);
		writeD(mapId);
		int clientWorldId = mapId;
		if (isInstance) {
			WorldMap map = World.getInstance().getWorldMap(mapId);
			WorldMapInstance instance = map == null ? null : map.getWorldMapInstance(instanceId);
			if (instance != null)
				clientWorldId = instance.getClientWorldId();
		}
		writeD(clientWorldId);
		writeF(x);
		writeF(y);
		writeF(z);
		writeC(heading);
	}
}
