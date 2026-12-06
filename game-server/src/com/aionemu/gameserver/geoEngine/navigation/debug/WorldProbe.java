package com.aionemu.gameserver.geoEngine.navigation.debug;

import com.aionemu.gameserver.geoEngine.navigation.BlockedSnapshot;
import com.aionemu.gameserver.geoEngine.navigation.movement.GeoGroundProbe;
import com.aionemu.gameserver.geoEngine.navigation.movement.GroundProbe;
import com.aionemu.gameserver.geoEngine.navigation.search.EdgeObstacles;

/**
 * The probe of the navigation debug search: the geo ground queries of one world and instance, and the blocked nodes of that instance. No
 * creature is treated as an obstacle here.
 */
record WorldProbe(GeoGroundProbe ground, BlockedSnapshot blockedNodes) implements GroundProbe, EdgeObstacles {

	@Override
	public float[] nearestHit(float[] from, float[] to, int ignoreId, float minLength) {
		return ground.nearestHit(from, to, ignoreId, minLength);
	}

	@Override
	public float[] groundAt(float x, float y, float checkZ) {
		return ground.groundAt(x, y, checkZ);
	}

	@Override
	public boolean blocked(int node) {
		return blockedNodes != null && blockedNodes.isBlocked(node);
	}

	@Override
	public boolean creatureAt(float[] point) {
		return false;
	}
}
