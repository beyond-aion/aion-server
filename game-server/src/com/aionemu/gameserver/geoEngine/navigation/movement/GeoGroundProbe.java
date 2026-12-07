package com.aionemu.gameserver.geoEngine.navigation.movement;

import com.aionemu.gameserver.geoEngine.collision.CollisionIntention;
import com.aionemu.gameserver.geoEngine.collision.IgnoreProperties;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.geoEngine.navigation.BlockedSnapshot;
import com.aionemu.gameserver.geoEngine.navigation.search.EdgeObstacles;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * The ground probe on the server's geo data of one world and instance, with the blocked nodes of that instance (null means none). No
 * creature is treated as an obstacle; the navigation debug uses it.
 *
 * <p>Surfaces come from the server's geometry. The nearest hit on the whole segment is returned. {@code ignoreId} is not used.
 * The ray uses the {@link CollisionIntention#DEFAULT_COLLISIONS} filter. The ground query takes physical surfaces, including
 * see-through ones such as gratings and bridges.
 */
public final class GeoGroundProbe implements GroundProbe, EdgeObstacles {

	/** How far above and below checkZ the ground is searched, in metres. The original server has no limit. */
	private static final float GROUND_SEARCH_DISTANCE = 100f;

	private final GeoService geo;
	private final int worldId;
	private final int instanceId;
	private final BlockedSnapshot blockedNodes;

	public GeoGroundProbe(GeoService geo, int worldId, int instanceId, BlockedSnapshot blockedNodes) {
		this.geo = geo;
		this.worldId = worldId;
		this.instanceId = instanceId;
		this.blockedNodes = blockedNodes;
	}

	/**
	 * A segment with a coordinate that is not finite counts as blocked.
	 */
	@Override
	public float[] nearestHit(float[] from, float[] to, int ignoreId, float minLength) {
		if (!PositionUtil.isFinite(from) || !PositionUtil.isFinite(to)) {
			return from.clone();
		}
		float dx = to[0] - from[0], dy = to[1] - from[1], dz = to[2] - from[2];
		if (dx * dx + dy * dy + dz * dz < minLength * minLength) {
			return null;
		}
		Vector3f hit = geo.getNearestCollisionPoint(worldId, from[0], from[1], from[2], to[0], to[1], to[2], instanceId,
				CollisionIntention.DEFAULT_COLLISIONS.getId(), IgnoreProperties.ANY_RACE);
		return hit == null ? null : new float[]{hit.x, hit.y, hit.z};
	}

	@Override
	public float[] groundAt(float x, float y, float checkZ) {
		float z = geo.getBestGroundZ(worldId, x, y, checkZ, GROUND_SEARCH_DISTANCE, instanceId);
		return Float.isNaN(z) ? null : new float[]{x, y, z};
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
