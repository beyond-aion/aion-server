package com.aionemu.gameserver.world.geo;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.ai.poll.AIQuestion;
import com.aionemu.gameserver.configs.main.GeoDataConfig;
import com.aionemu.gameserver.configs.main.GeoDataConfig.Mode;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.geoEngine.GeoWorldLoader;
import com.aionemu.gameserver.geoEngine.bounding.BoundingBox;
import com.aionemu.gameserver.geoEngine.collision.CollisionIntention;
import com.aionemu.gameserver.geoEngine.collision.CollisionResults;
import com.aionemu.gameserver.geoEngine.collision.IgnoreProperties;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.geoEngine.models.GeoMap;
import com.aionemu.gameserver.geoEngine.navigation.BlockedNodes;
import com.aionemu.gameserver.geoEngine.navigation.NavigationLoader;
import com.aionemu.gameserver.geoEngine.navigation.model.Graph;
import com.aionemu.gameserver.model.GameEngine;
import com.aionemu.gameserver.model.Race;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.house.HouseDoorState;
import com.aionemu.gameserver.model.templates.npc.NpcTemplate;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.world.World;
import com.aionemu.gameserver.world.WorldMapType;
import com.aionemu.gameserver.world.WorldPosition;

/**
 * @author ATracer
 */
public class GeoService implements GameEngine {

	private final Map<Integer, GeoMap> geoMaps = new HashMap<>();
	private final Map<Integer, Graph> navigationGraphs = new HashMap<>();
	private final Map<Integer, BlockedNodes> blockedNodes = new HashMap<>();

	@Override
	public void init() {
		DataManager.WORLD_MAPS_DATA.forEach(map -> geoMaps.put(map.getMapId(), new GeoMap(map.getMapId())));
		switch (GeoDataConfig.MODE) {
			case MATERIALS_ONLY -> LoggerFactory.getLogger(GeoService.class).warn("Geo data is disabled with only materials active. Obstacle detection, terrain checks and terrain-based effects, such as lava damage, will not work.");
			case OFF -> {
				LoggerFactory.getLogger(GeoService.class).warn("Geo data is disabled. Obstacle detection, terrain checks and environment effects, such as lava damage, fortress shields or EoR recovery zones will not work.");
				return;
			}
		}
		GeoWorldLoader.load(geoMaps.values());
		if (GeoDataConfig.NAVIGATION_ENABLE && GeoDataConfig.MODE == Mode.ON) {
			NavigationLoader.loadMaps(geoMaps.values(), Path.of(GeoDataConfig.NAVIGATION_DIRECTORY)).forEach((worldId, navigation) -> {
				navigationGraphs.put(worldId, navigation.graph());
				blockedNodes.put(worldId, new BlockedNodes(navigation.blockedNodes(), (type, id, instanceId) -> isDespawnableActive(worldId, type, id, instanceId),
					instanceId -> World.getInstance().getWorldMap(worldId).getWorldMapInstance(instanceId) != null));
			});
		}
	}

	/**
	 * @return The navigation graph of the world, or null if it has none (navigation disabled, or its file is missing or broken).
	 */
	public Graph getNavigationGraph(int worldId) {
		return navigationGraphs.get(worldId);
	}

	/**
	 * @return The blocked nodes of the world's navigation graph, or null if it has none.
	 */
	public BlockedNodes getBlockedNodes(int worldId) {
		return blockedNodes.get(worldId);
	}

	/**
	 * @return True if the despawnable with the baked type and id is active in the instance, see {@link GeoMap#isDespawnableActive}.
	 */
	public boolean isDespawnableActive(int worldId, int type, int id, int instanceId) {
		GeoMap map = geoMaps.get(worldId);
		return map != null && map.isDespawnableActive(type, id, instanceId);
	}

	/**
	 * @return The surface Z coordinate at the objects position, nearest to the given zMax value at the given position or {@link Float#NaN} if not found
	 *         / less than zMin.
	 */
	public float getZ(VisibleObject object, float zMax, float zMin) {
		return getZ(object.getWorldId(), object.getX(), object.getY(), zMax, zMin, object.getInstanceId());
	}

	/**
	 * @return The surface Z coordinate nearest to the given Z value at the given position or {@link Float#NaN} if not found.
	 */
	public float getZ(int worldId, float x, float y, float z, int instanceId) {
		return getZ(worldId, x, y, z + 2, z - 2, instanceId);
	}

	/**
	 * @return The surface Z coordinate nearest to the given zMax value at the given position or {@link Float#NaN} if not found / less than zMin.
	 */
	public float getZ(int worldId, float x, float y, float zMax, float zMin, int instanceId) {
		return geoMaps.get(worldId).getZ(x, y, zMax, zMin, instanceId);
	}

	/**
	 * @return The ground height at the position that is closest to checkZ, see {@link GeoMap#getBestGroundZ}, or {@link Float#NaN} if none.
	 */
	public float getBestGroundZ(int worldId, float x, float y, float checkZ, float maxDistance, int instanceId) {
		return geoMaps.get(worldId).getBestGroundZ(x, y, checkZ, maxDistance, instanceId);
	}

	/**
	 * @return The contact point of the nearest hit on the segment, see {@link GeoMap#getNearestCollisionPoint}, or null if the segment is free.
	 */
	public Vector3f getNearestCollisionPoint(int worldId, float x, float y, float z, float targetX, float targetY, float targetZ, int instanceId,
		byte intentions, IgnoreProperties ignoreProperties) {
		return geoMaps.get(worldId).getNearestCollisionPoint(x, y, z, targetX, targetY, targetZ, instanceId, intentions, ignoreProperties);
	}

	/**
	 * @return The upward unit normal of the surface {@link #getZ(int, float, float, float, float, int)} finds, or null if there is none.
	 */
	public Vector3f getSurfaceNormal(int worldId, float x, float y, float zMax, float zMin, int instanceId) {
		return geoMaps.get(worldId).getSurfaceNormal(x, y, zMax, zMin, instanceId);
	}

	/**
	 * @return The surface Z coordinate at the objects position, nearest to the given zMax value, or {@link Float#NaN} if not found / less than zMin /
	 *         too steep to stand on.
	 */
	public float getWalkableZ(VisibleObject object, float zMax, float zMin) {
		return geoMaps.get(object.getWorldId()).getZ(object.getX(), object.getY(), zMax, zMin, object.getInstanceId(), true);
	}

	public CollisionResults getCollisions(VisibleObject object, float x, float y, float z) {
		return geoMaps.get(object.getWorldId()).getCollisions(object.getX(), object.getY(), object.getZ() + getSeeCheckOffset(object), x, y, z,
			object.getInstanceId(), CollisionIntention.DEFAULT_COLLISIONS.getId(), null);
	}

	public CollisionResults getCollisions(VisibleObject object, float objectZ, float x, float y, float z) {
		return geoMaps.get(object.getWorldId()).getCollisions(object.getX(), object.getY(), objectZ, x, y, z, object.getInstanceId(),
			CollisionIntention.DEFAULT_COLLISIONS.getId(), null);
	}

	/**
	 * @return True if object has unobstructed view on its target. An NPC that passes walls ({@link Npc#passesWalls()}) always has one.
	 */
	public boolean canSee(VisibleObject object, VisibleObject target) {
		return canSee(object, object.getX(), object.getY(), object.getZ(), target);
	}

	/**
	 * @return True if object would have unobstructed view on its target when standing at the given position, see
	 *         {@link #canSee(VisibleObject, VisibleObject)}. An NPC that passes walls ({@link Npc#passesWalls()}) always has one.
	 *         <p>
	 *         This overload exists for the navigation: before an NPC walks to a point, it asks whether it would see its target from there.
	 *         The position of the object is therefore not used here, only its size, race, AI settings, map and instance.
	 */
	public boolean canSee(VisibleObject object, float objectX, float objectY, float objectZ, VisibleObject target) {
		if (object instanceof Npc npc && npc.passesWalls())
			return true;
		return geoCanSee(object, objectX, objectY, objectZ, target);
	}

	/**
	 * Line of sight by the geo data alone: unlike {@link #canSee(VisibleObject, VisibleObject)}, an NPC that passes walls gets no free view.
	 * <p>
	 * It exists for the area check of skills, which asks whether a wall lies between the first target and a creature in the area. There the
	 * object is not the attacker but the center of the area. If that center is an NPC that passes walls, for example one that casts an area
	 * skill around itself, canSee would let the skill hit everyone behind walls.
	 */
	public boolean canSeeWithoutPassWallException(VisibleObject object, VisibleObject target) {
		return geoCanSee(object, object.getX(), object.getY(), object.getZ(), target);
	}

	private boolean geoCanSee(VisibleObject object, float objectX, float objectY, float objectZ, VisibleObject target) {
		if (!GeoDataConfig.CANSEE_ENABLE)
			return true;

		float objectSeeCheckZ = objectZ + getSeeCheckOffset(object);
		float targetSeeCheckZ = target.getZ() + getSeeCheckOffset(target);
		float x = objectX;
		float y = objectY;
		float targetX = target.getX();
		float targetY = target.getY();
		if (object instanceof Npc npc && npc.getAi().ask(AIQuestion.CONSIDER_BOUNDS_IN_CAN_SEE_CHECK_WHEN_ATTACKING)) {
			double rad = Math.toRadians(PositionUtil.calculateAngleFrom(objectX, objectY, targetX, targetY));
			x += (float) (Math.cos(rad) * object.getObjectTemplate().getBoundRadius().getMaxOfFrontAndSide());
			y += (float) (Math.sin(rad) * object.getObjectTemplate().getBoundRadius().getMaxOfFrontAndSide());
		}
		if (target instanceof Npc npc && npc.getAi().ask(AIQuestion.CONSIDER_BOUNDS_IN_CAN_SEE_CHECK_WHEN_ATTACKED)) {
			double rad = Math.toRadians(PositionUtil.calculateAngleFrom(targetX, targetY, objectX, objectY));
			targetX += (float) (Math.cos(rad) * target.getObjectTemplate().getBoundRadius().getMaxOfFrontAndSide());
			targetY += (float) (Math.sin(rad) * target.getObjectTemplate().getBoundRadius().getMaxOfFrontAndSide());
		}
		Race race = null;
		int staticId = -1;
		if (target.getSpawn() != null) {
			staticId = target.getSpawn().getStaticId();
		}
		if (object instanceof Creature creature) {
			race = creature.getRace();
		}
		IgnoreProperties ignoreProperties = IgnoreProperties.of(race, staticId);
		return geoMaps.get(object.getWorldId()).canSee(x, y, objectSeeCheckZ, targetX, targetY, targetSeeCheckZ, object.getInstanceId(), ignoreProperties);
	}

	public boolean canSee(VisibleObject object, float targetX, float targetY, float targetZ, IgnoreProperties ignoreProperties) {
		float zOffset = getSeeCheckOffset(object);
		return geoMaps.get(object.getWorldId()).canSee(object.getX(), object.getY(), object.getZ() + zOffset, targetX, targetY, targetZ + zOffset,
			object.getInstanceId(), ignoreProperties);
	}

	public float getSeeCheckOffset(VisibleObject object) {
		float height = object.getObjectTemplate().getBoundRadius().getUpper();
		if (object instanceof Player p && p.isTransformed() && p.getTransformModel().cantMove()) {
			NpcTemplate t = DataManager.NPC_DATA.getNpcTemplate(p.getTransformModel().getModelId());
			if (t != null)
				return t.getBoundRadius().getUpper();
		}
		return height > 2.5f ? height / 2 : 1.25f;
	}

	public Vector3f getClosestCollision(Creature object, float x, float y, float z) {
		return getClosestCollision(object, x, y, z, true, CollisionIntention.DEFAULT_COLLISIONS.getId(), IgnoreProperties.ANY_RACE);
	}

	public Vector3f getClosestCollision(Creature object, float x, float y, float z, boolean atNearGroundZ, byte intentions, IgnoreProperties ignoreProperties) {
		return geoMaps.get(object.getWorldId()).getClosestCollision(object.getX(), object.getY(), object.getZ(), x, y, z, atNearGroundZ,
			object.getInstanceId(), intentions, ignoreProperties);
	}

	/**
	 * Terrain agnostic check. It will move along the terrain and only return collisions which are actual obstacles, like trees, walls or steep hills.
	 * Inclines <= 45° will not be considered as collisions.
	 * On steep slopes and cliffs it'll return the position nearest to where you can still walk.
	 */
	public Vector3f findMovementCollision(Creature creature, float directionAngle, float maxDistance) {
		double rad = Math.toRadians(directionAngle);
		float x1 = (float) (Math.cos(rad) * maxDistance);
		float y1 = (float) (Math.sin(rad) * maxDistance);
		Vector3f startPos;
		GeoMap map = geoMaps.get(creature.getWorldId());
		if (creature instanceof Player player) {
			startPos = calculateCurrentGeoPosition(player);
			if (creature.isFlying())
				return map.getClosestCollision(startPos.getX(), startPos.getY(), startPos.getZ(), startPos.getX() + x1, startPos.getY() + y1,
					startPos.getZ(), false, creature.getInstanceId(), CollisionIntention.DEFAULT_COLLISIONS.getId(), IgnoreProperties.ANY_RACE);
		} else
			startPos = new Vector3f(creature.getX(), creature.getY(), creature.getZ());
		return map.findMovementCollision(startPos, startPos.getX() + x1, startPos.getY() + y1, creature.getInstanceId());
	}

	/**
	 * @return True if anything blocks the straight segment between the two points. The cast runs on past the target by the given distance, so a wall
	 *         touching its edge blocks too.
	 */
	public boolean isSegmentBlocked(Creature creature, float x, float y, float z, float targetX, float targetY, float targetZ, float extension) {
		if (extension != 0) {
			Vector3f direction = new Vector3f(targetX - x, targetY - y, targetZ - z);
			if (direction.length() > 0.001f) {
				direction.normalizeLocal().multLocal(extension);
				targetX += direction.getX();
				targetY += direction.getY();
				targetZ += direction.getZ();
			}
		}
		return geoMaps.get(creature.getWorldId()).hasCollision(x, y, z, targetX, targetY, targetZ, creature.getInstanceId(),
			CollisionIntention.DEFAULT_COLLISIONS.getId(), IgnoreProperties.ANY_RACE);
	}

	private Vector3f calculateCurrentGeoPosition(Player player) {
		WorldPosition approximatePos = player.getPosition();
		WorldPosition lastPos = player.getMoveController().getLastPositionFromClient();
		if (lastPos == null)
			return new Vector3f(approximatePos.getX(), approximatePos.getY(), approximatePos.getZ());
		// client sends CM_MOVE in intervals when moving straight, so we search for possible collisions between lastPos and the server side position
		return geoMaps.get(approximatePos.getMapId()).getClosestCollision(lastPos.getX(), lastPos.getY(), lastPos.getZ(), approximatePos.getX(),
			approximatePos.getY(), approximatePos.getZ(), true, approximatePos.getInstanceId(), CollisionIntention.DEFAULT_COLLISIONS.getId(),
			IgnoreProperties.ANY_RACE);
	}

	public void spawnPlaceableObject(int worldId, int instanceId, int staticId) {
		geoMaps.get(worldId).spawnPlaceableObject(instanceId, staticId);
		invalidateBlockedNodes(worldId, instanceId);
	}

	public void despawnPlaceableObject(int worldId, int instanceId, int staticId) {
		geoMaps.get(worldId).despawnPlaceableObject(instanceId, staticId);
		invalidateBlockedNodes(worldId, instanceId);
	}

	public void updateTown(Race race, int townId, int level) {
		switch (race) {
			case ELYOS -> {
				geoMaps.get(WorldMapType.ORIEL.getId()).updateTownToLevel(townId, level);
			}
			case ASMODIANS -> {
				geoMaps.get(WorldMapType.PERNON.getId()).updateTownToLevel(townId, level);
			}
		}
	}

	public void setHouseDoorState(int worldId, int instanceId, int houseAddress, HouseDoorState state) {
		geoMaps.get(worldId).setHouseDoorState(instanceId, houseAddress, state);
		invalidateBlockedNodes(worldId, instanceId);
	}

	public void setDoorState(int worldId, int instanceId, int doorId, boolean open) {
		geoMaps.get(worldId).setDoorState(instanceId, doorId, open);
		invalidateBlockedNodes(worldId, instanceId);
	}

	/**
	 * Tells the blocked-node cache of the instance that the activity of its despawnable objects changed. Called after each change of the
	 * despawnable state of one instance, see {@link GeoMap#isDespawnableActive}.
	 */
	private void invalidateBlockedNodes(int worldId, int instanceId) {
		BlockedNodes blocked = blockedNodes.get(worldId);
		if (blocked != null)
			blocked.invalidateInstance(instanceId);
	}

	/**
	 * Releases the cached state of an instance that was destroyed. Instance ids are never reused, so the released state is never needed again.
	 */
	public void removeInstance(int worldId, int instanceId) {
		BlockedNodes blocked = blockedNodes.get(worldId);
		if (blocked != null)
			blocked.removeInstance(instanceId);
		GeoMap map = geoMaps.get(worldId);
		if (map != null)
			map.removeInstance(instanceId);
	}

	/**
	 * Invalidates the blocked-node cache of every instance of every world. Used for changes that are not bound to one world, such as the event theme.
	 */
	public void invalidateBlockedNodes() {
		blockedNodes.values().forEach(BlockedNodes::invalidate);
	}

	public BoundingBox getDoorBounds(int worldId, int doorId) {
		return geoMaps.get(worldId).getDoorBounds(doorId);
	}

	public boolean worldHasTerrainMaterials(int worldId) {
		return geoMaps.get(worldId).hasTerrainMaterials();
	}

	public int getTerrainMaterialAt(int worldId, float x, float y, float z, int instanceId) {
		return geoMaps.get(worldId).getTerrainMaterialAt(x, y, z, instanceId);
	}

	public static GeoService getInstance() {
		return SingletonHolder.instance;
	}

	private static final class SingletonHolder {

		protected static final GeoService instance = new GeoService();
	}
}
