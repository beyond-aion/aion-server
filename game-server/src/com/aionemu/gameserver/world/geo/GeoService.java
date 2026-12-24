package com.aionemu.gameserver.world.geo;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.IntPredicate;

import org.slf4j.LoggerFactory;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.ai.poll.AIQuestion;
import com.aionemu.gameserver.configs.main.GeoDataConfig;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.geoEngine.GeoWorldLoader;
import com.aionemu.gameserver.geoEngine.bounding.BoundingBox;
import com.aionemu.gameserver.geoEngine.collision.CollisionIntention;
import com.aionemu.gameserver.geoEngine.collision.CollisionResults;
import com.aionemu.gameserver.geoEngine.collision.IgnoreProperties;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.geoEngine.models.GeoMap;
import com.aionemu.gameserver.geoEngine.scene.Geometry;
import com.aionemu.gameserver.model.GameEngine;
import com.aionemu.gameserver.model.Race;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.model.house.HouseDoorState;
import com.aionemu.gameserver.model.templates.npc.NpcTemplate;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.world.WorldMapType;
import com.aionemu.gameserver.world.WorldPosition;

/**
 * @author ATracer
 */
public class GeoService implements GameEngine {

	private static final IntPredicate HAS_MATERIAL_SKILLS = materialId -> DataManager.MATERIAL_DATA.getTemplate(materialId) != null;
	private static final IntPredicate IS_NO_BREATHING_MATERIAL = materialId -> materialId == GeoMap.NO_BREATHING_MATERIAL_ID;
	private static final int MAX_RANDOM_PLACES = 32;
	private static final float MIN_DISTANCE_TO_OBSTACLE = 0.5f;
	private static final float MAX_PLACE_HEIGHT_DIFFERENCE = 3;
	private final Map<Integer, GeoMap> geoMaps = new HashMap<>();
	private final Set<Integer> skillMaterialWorldIds = new HashSet<>();

	@Override
	public void init() {
		DataManager.WORLD_MAPS_DATA.forEach(map -> geoMaps.put(map.getMapId(), new GeoMap(map.getMapId())));
		switch (GeoDataConfig.MODE) {
			case MATERIALS_ONLY -> LoggerFactory.getLogger(GeoService.class).warn("Geo data is disabled with only materials active. Obstacle detection, terrain checks and terrain-based effects, such as lava damage or drowning, will not work.");
			case OFF -> {
				LoggerFactory.getLogger(GeoService.class).warn("Geo data is disabled. Obstacle detection, terrain checks and environment effects, such as lava damage, drowning, fortress shields or EoR recovery zones will not work.");
				return;
			}
		}
		GeoWorldLoader.load(geoMaps.values());
		geoMaps.forEach((worldId, geoMap) -> {
			if (geoMap.hasMaterial(HAS_MATERIAL_SKILLS))
				skillMaterialWorldIds.add(worldId);
		});
	}

	/**
	 * @return The surface Z coordinate at the objects position, nearest to the given zMax value at the given position or {@link Float#NaN} if not found
	 *         / less than zMin.
	 */
	public float getZ(VisibleObject object, float zMax, float zMin) {
		return getZ(object.getWorldId(), object.getX(), object.getY(), zMax, zMin, object.getInstanceId());
	}

	/**
	 * @return The z coordinate of the ground below the given position, or above it if there's none below, or {@link Float#NaN} if there's no surface.
	 * @see GeoMap#getGroundZ(float, float, float, int)
	 */
	public float getGroundZ(int worldId, float x, float y, float z, int instanceId) {
		return geoMaps.get(worldId).getGroundZ(x, y, z, instanceId);
	}

	/**
	 * Finds a place for something next to a position. It can be reached on foot from there, so it's not inside or behind an obstacle and not at the
	 * bottom of a cliff. If the place in the given direction can't be reached, random ones around the position are tried, the first ones close to that
	 * direction.
	 * 
	 * @param angle
	 *          direction from the position to the place, in degrees
	 * @param distance
	 *          distance to the place
	 * @param maxDistance
	 *          maximum distance to a random place
	 * @return The place next to the position or the position itself if there's none. Without geo data, it's always the one in the given direction.
	 */
	public Vector3f findReachablePlace(int worldId, int instanceId, float x, float y, float z, float angle, float distance, float maxDistance) {
		return findPlace(worldId, instanceId, x, y, z, angle, distance, maxDistance, false);
	}

	/**
	 * Same as {@link #findReachablePlace(int, int, float, float, float, float, float, float)} for a position that may be inside an obstacle, because
	 * the object there is one itself, like an obelisk. If no place can be reached from there, this finds one which has a way out instead.
	 */
	public Vector3f findPlaceNextToObject(int worldId, int instanceId, float x, float y, float z, float angle, float distance, float maxDistance) {
		return findPlace(worldId, instanceId, x, y, z, angle, distance, maxDistance, true);
	}

	private Vector3f findPlace(int worldId, int instanceId, float x, float y, float z, float angle, float distance, float maxDistance,
		boolean mayBeInsideObstacle) {
		if (GeoDataConfig.MODE != GeoDataConfig.Mode.ON) {
			double radian = Math.toRadians(angle);
			return new Vector3f(x + (float) Math.cos(radian) * distance, y + (float) Math.sin(radian) * distance, z);
		}
		float groundZ = getGroundZ(worldId, x, y, z + 1, instanceId);
		float startZ = Math.abs(groundZ - z) <= MAX_PLACE_HEIGHT_DIFFERENCE ? groundZ : z;
		Vector3f place = findPlace(angle, distance, maxDistance, (direction, placeDistance) -> {
			if (walk(worldId, instanceId, x, y, startZ, direction, placeDistance + MIN_DISTANCE_TO_OBSTACLE) == null)
				return null;
			return walk(worldId, instanceId, x, y, startZ, direction, placeDistance);
		});
		if (place == null && mayBeInsideObstacle) {
			place = findPlace(angle, distance, maxDistance, (direction, placeDistance) -> {
				float placeX = x + direction.getX() * placeDistance;
				float placeY = y + direction.getY() * placeDistance;
				float placeZ = getGroundZ(worldId, placeX, placeY, startZ + 1, instanceId);
				if (!(Math.abs(placeZ - startZ) <= MAX_PLACE_HEIGHT_DIFFERENCE))
					return null;
				return walk(worldId, instanceId, placeX, placeY, placeZ, direction, 2) == null ? null : new Vector3f(placeX, placeY, placeZ);
			});
		}
		return place == null ? new Vector3f(x, y, z) : place;
	}

	/**
	 * @param finder
	 *          returns the place in the given direction and distance or null if it's not suitable
	 */
	private Vector3f findPlace(float angle, float distance, float maxDistance, BiFunction<Vector3f, Float, Vector3f> finder) {
		for (int attempt = 0; attempt <= MAX_RANDOM_PLACES; attempt++) {
			float maxDeviation = 180f * attempt / MAX_RANDOM_PLACES;
			double radian = Math.toRadians(attempt == 0 ? angle : angle + Rnd.nextFloat(-maxDeviation, maxDeviation));
			float placeDistance = attempt == 0 ? distance : Rnd.nextFloat(1, maxDistance);
			Vector3f place = finder.apply(new Vector3f((float) Math.cos(radian), (float) Math.sin(radian), 0), placeDistance);
			if (place != null)
				return place;
		}
		return null;
	}

	/**
	 * @return The position at the given distance or null if something is in the way.
	 */
	private Vector3f walk(int worldId, int instanceId, float x, float y, float z, Vector3f direction, float distance) {
		float targetX = x + direction.getX() * distance;
		float targetY = y + direction.getY() * distance;
		Vector3f end = geoMaps.get(worldId).findMovementCollision(new Vector3f(x, y, z), targetX, targetY, instanceId,
			CollisionIntention.DEFAULT_COLLISIONS.getId(), IgnoreProperties.ANY_RACE);
		return PositionUtil.isInRange(end.getX(), end.getY(), targetX, targetY, 0.01f) ? end : null;
	}

	/**
	 * @return The surface Z coordinate nearest to the given zMax value at the given position or {@link Float#NaN} if not found / less than zMin.
	 */
	public float getZ(int worldId, float x, float y, float zMax, float zMin, int instanceId) {
		return geoMaps.get(worldId).getZ(x, y, zMax, zMin, instanceId);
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
	 * @return True if object has unobstructed view on its target.
	 */
	public boolean canSee(VisibleObject object, VisibleObject target) {
		float objectSeeCheckZ = object.getZ() + getSeeCheckOffset(object);
		float targetSeeCheckZ = target.getZ() + getSeeCheckOffset(target);
		float x = object.getX();
		float y = object.getY();
		float targetX = target.getX();
		float targetY = target.getY();
		if (object instanceof Npc npc && npc.getAi().ask(AIQuestion.CONSIDER_BOUNDS_IN_CAN_SEE_CHECK_WHEN_ATTACKING)) {
			double rad = Math.toRadians(PositionUtil.calculateAngleFrom(object, target));
			x += (float) (Math.cos(rad) * object.getObjectTemplate().getBoundRadius().getMaxOfFrontAndSide());
			y += (float) (Math.sin(rad) * object.getObjectTemplate().getBoundRadius().getMaxOfFrontAndSide());
		}
		if (target instanceof Npc npc && npc.getAi().ask(AIQuestion.CONSIDER_BOUNDS_IN_CAN_SEE_CHECK_WHEN_ATTACKED)) {
			double rad = Math.toRadians(PositionUtil.calculateAngleFrom(target, object));
			targetX += (float) (Math.cos(rad) * target.getObjectTemplate().getBoundRadius().getMaxOfFrontAndSide());
			targetY += (float) (Math.sin(rad) * target.getObjectTemplate().getBoundRadius().getMaxOfFrontAndSide());
		}
		Race race = null;
		int staticId = 0;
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
		Vector3f startPos = creature instanceof Player player ? calculateCurrentGeoPosition(player) : new Vector3f(creature.getX(), creature.getY(), creature.getZ());
		return findMovementCollision(creature, startPos, startPos.getX() + x1, startPos.getY() + y1, CollisionIntention.DEFAULT_COLLISIONS.getId(), IgnoreProperties.ANY_RACE);
	}

	/**
	 * Terrain agnostic check toward the given target XY.
	 *
	 * @see #findMovementCollision(Creature, float, float)
	 */
	public Vector3f findMovementCollision(Creature creature, float targetX, float targetY, byte intentions, IgnoreProperties ignoreProperties) {
		Vector3f startPos = creature instanceof Player player ? calculateCurrentGeoPosition(player) : new Vector3f(creature.getX(), creature.getY(), creature.getZ());
		return findMovementCollision(creature, startPos, targetX, targetY, intentions, ignoreProperties);
	}

	private Vector3f findMovementCollision(Creature creature, Vector3f startPos, float targetX, float targetY, byte intentions, IgnoreProperties ignoreProperties) {
		GeoMap map = geoMaps.get(creature.getWorldId());
		if (creature.isFlying() || creature instanceof Npc npc && npc.getSpawn() != null && npc.getSpawn().isAerialSpawn())
			return map.getClosestCollision(startPos.getX(), startPos.getY(), startPos.getZ(), targetX, targetY, startPos.getZ(), false,
				creature.getInstanceId(), intentions, ignoreProperties);
		return map.findMovementCollision(startPos, targetX, targetY, creature.getInstanceId(), intentions, ignoreProperties);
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

	public Vector3f calculateCurrentGeoPosition(Player player) {
		WorldPosition approximatePos = player.getPosition();
		WorldPosition lastPos = player.getMoveController().getLastPositionFromClient();
		if (lastPos == null)
			return new Vector3f(approximatePos.getX(), approximatePos.getY(), approximatePos.getZ());
		// client sends CM_MOVE in intervals when moving straight, so we search for possible collisions between lastPos and the server side position
		return geoMaps.get(approximatePos.getMapId()).getClosestCollision(lastPos.getX(), lastPos.getY(), lastPos.getZ(), approximatePos.getX(),
			approximatePos.getY(), approximatePos.getZ(), !player.isFlying(), approximatePos.getInstanceId(), CollisionIntention.DEFAULT_COLLISIONS.getId(),
			IgnoreProperties.ANY_RACE);
	}

	public void spawnPlaceableObject(int worldId, int instanceId, int staticId) {
		geoMaps.get(worldId).spawnPlaceableObject(instanceId, staticId);
	}

	public void despawnPlaceableObject(int worldId, int instanceId, int staticId) {
		geoMaps.get(worldId).despawnPlaceableObject(instanceId, staticId);
	}

	public void updateTown(Race race, int townId, int level) {
		switch (race) {
			case ELYOS -> geoMaps.get(WorldMapType.ORIEL.getId()).updateTownToLevel(townId, level);
			case ASMODIANS -> geoMaps.get(WorldMapType.PERNON.getId()).updateTownToLevel(townId, level);
		}
	}

	public void setHouseDoorState(int worldId, int instanceId, int houseAddress, HouseDoorState state) {
		geoMaps.get(worldId).setHouseDoorState(instanceId, houseAddress, state);
	}

	public void setDoorState(int worldId, int instanceId, int doorId, boolean open) {
		geoMaps.get(worldId).setDoorState(instanceId, doorId, open);
	}

	public BoundingBox getDoorBounds(int worldId, int doorId) {
		return geoMaps.get(worldId).getDoorBounds(doorId);
	}

	/**
	 * @return True if the given world has meshes with a pass-by material.
	 * @see GeoMap#isPassByMaterial(int)
	 */
	public boolean worldHasPassByMaterials(int worldId) {
		GeoMap geoMap = geoMaps.get(worldId);
		return geoMap != null && geoMap.hasPassByMaterials();
	}

	/**
	 * @return The first mesh with a pass-by material which the object passed through on its way from the given position to its current one or null.
	 * @see GeoMap#findPassByMaterialGeometry(float, float, float, float, float, float)
	 */
	public Geometry findPassByMaterialGeometry(VisibleObject object, float fromX, float fromY, float fromZ) {
		return geoMaps.get(object.getWorldId()).findPassByMaterialGeometry(fromX, fromY, fromZ, object.getX(), object.getY(), object.getZ());
	}

	/**
	 * @return True if a terrain or mesh surface of the given world has a material with skills.
	 */
	public boolean worldHasSkillMaterials(int worldId) {
		return skillMaterialWorldIds.contains(worldId);
	}

	/**
	 * @return The ID of the material with skills on the surface the creature stands on or 0. Always 0 for flying players.
	 * @see GeoMap#getMaterialAt(float, float, float, int)
	 */
	public int getSkillMaterialAt(Creature creature) {
		return getMaterialAt(creature, HAS_MATERIAL_SKILLS);
	}

	/**
	 * @return True if the surface the object stands on is water it cannot breathe in. Always false for flying players.
	 */
	public boolean isInNoBreathingMaterial(VisibleObject object) {
		return getMaterialAt(object, IS_NO_BREATHING_MATERIAL) != 0;
	}

	private int getMaterialAt(VisibleObject object, IntPredicate materialFilter) {
		if (object instanceof Player player && !touchesSurfaceMaterials(player))
			return 0;
		GeoMap geoMap = geoMaps.get(object.getWorldId());
		float x = object.getX(), y = object.getY(), z = object.getZ();
		if (!geoMap.mayHaveMaterialAt(x, y, z, materialFilter))
			return 0;
		int materialId = geoMap.getMaterialAt(x, y, z, object.getInstanceId());
		return materialId != 0 && materialFilter.test(materialId) ? materialId : 0;
	}

	/**
	 * Players touch surface materials only while standing, riding, resting or dead. Flying over lava or water does nothing. Gliding doesn't change
	 * the stance: gliding off the ground still touches the materials, gliding out of free flight doesn't.
	 */
	private static boolean touchesSurfaceMaterials(Player player) {
		return switch (player.getState() & CreatureState.ANY_STANCE.getId()) {
			case 1, 4, 5, 7 -> true; // standing, riding, resting, dead
			default -> false;
		};
	}

	public static GeoService getInstance() {
		return SingletonHolder.instance;
	}

	private static final class SingletonHolder {

		protected static final GeoService instance = new GeoService();
	}
}
