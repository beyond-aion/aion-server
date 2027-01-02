package com.aionemu.gameserver.geoEngine.models;

import java.util.*;
import java.util.function.IntPredicate;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.configs.main.GeoDataConfig;
import com.aionemu.gameserver.configs.main.GeoDataConfig.Mode;
import com.aionemu.gameserver.geoEngine.bounding.BoundingBox;
import com.aionemu.gameserver.geoEngine.collision.*;
import com.aionemu.gameserver.geoEngine.math.Ray;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.geoEngine.scene.*;
import com.aionemu.gameserver.model.house.HouseDoorState;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.world.WorldMapType;

/**
 * @author Mr. Poke
 */
public class GeoMap extends Node {

	private static final Logger log = LoggerFactory.getLogger(GeoMap.class);
	public static final float COLLISION_CHECK_Z_OFFSET = 1;
	private static final float COLLISION_BOUND_OFFSET = 0.5f;
	private static final float MAX_GRAZING_BACKOFF_MULTIPLIER = 2f; // keep COLLISION_BOUND_OFFSET * this <= COLLISION_CHECK_Z_OFFSET (1 step)
	private static final float MIN_MOVEMENT_EPSILON = 0.05f;
	private static final float STEP_OVERLAP_EPSILON = 0.005f;
	private static final int MATERIAL_CHUNK_SIZE = 256;
	private static final Vector3f DOWN = new Vector3f(0, 0, -1);
	private static final Vector3f UP = new Vector3f(0, 0, 1);
	public static final int NO_BREATHING_MATERIAL_ID = 10;
	private static final float MATERIAL_SURFACE_Z_TOLERANCE = 2;
	private static final float SURFACE_ABOVE_TOLERANCE = 0.1f;
	private static final float MAX_SURFACE_DISTANCE = 10000;
	private static final float GROUND_STEP_UP_HEIGHT = 0.5f;
	private static final float SURFACE_ABOVE_RANK = 10000;
	private static final byte MATERIAL_SURFACE_INTENTIONS = (byte) (CollisionIntention.PHYSICAL.getId() | CollisionIntention.MATERIAL.getId());
	private static final float MIN_PASS_BY_DISTANCE = 0.0316f;

	private Terrain terrain;
	private List<Spatial> pendingChildren;
	private ObjectGrid objectGrid;

	private final Map<Integer, PlaceableNode> despawnables = new HashMap<>();
	private final Map<Integer, List<TownObjectNode>> despawnableTownObjects = new HashMap<>();
	private final Map<Integer, HouseDoorNode> despawnableHouseDoors = new HashMap<>();
	private final Map<Integer, DoorNode[]> despawnableDoors = new HashMap<>();
	private final int mapId;
	private final BitSet meshMaterialIds = new BitSet(256);
	private final Map<Integer, List<MaterialBounds>> materialBoundsByChunk = new HashMap<>();
	private final List<PassByMaterial> passByMaterialGeometries = new ArrayList<>();

	public GeoMap(int mapId) {
		super(null);
		this.mapId = mapId;
	}

	public int getMapId() {
		return mapId;
	}

	@Override
	public int attachChild(Spatial child) {
		switch (child) {
			case PlaceableNode placeable -> despawnables.put(placeable.getStaticId(), placeable);
			case HouseDoorNode houseDoor -> despawnableHouseDoors.put(houseDoor.getHouseAddress(), houseDoor);
			case TownObjectNode townObject -> despawnableTownObjects.computeIfAbsent(townObject.getTownId(), k -> new ArrayList<>()).add(townObject);
			case DoorNode door -> {
				DoorNode[] doorStates = despawnableDoors.computeIfAbsent(door.getStaticId(), k -> new DoorNode[2]);
				doorStates[door.isOpenState() ? 1 : 0] = door;
			}
			default -> {}
		}
		if (pendingChildren == null)
			pendingChildren = new ArrayList<>();
		pendingChildren.add(child);
		return children.length;
	}

	@Override
	public void updateModelBound() {
		if (pendingChildren == null)
			return;
		attachChildren(pendingChildren);
		pendingChildren = null;
		objectGrid = children.length == 0 ? null : new ObjectGrid(children);
	}

	@Override
	public int collideWith(Collidable other, CollisionResults results) {
		if (objectGrid == null)
			return 0;
		return other instanceof Ray ray ? objectGrid.collideWith(ray, results) : super.collideWith(other, results);
	}

	public boolean hasTerrain() {
		return terrain != null;
	}

	public boolean hasTerrainMaterials() {
		return terrain != null && terrain.hasMaterials();
	}

	public void setTerrain(Terrain terrain) {
		this.terrain = terrain;
	}

	public int getEntityCount() {
		return children.length + (pendingChildren == null ? 0 : pendingChildren.size());
	}

	/**
	 * @return The surface Z coordinate nearest to the given zMax value at the given position or {@link Float#NaN} if not found / less than zMin.
	 */
	public float getZ(float x, float y, float zMax, float zMin, int instanceId) {
		return getZ(x, y, zMax, zMin, instanceId, false);
	}

	/**
	 * @return The surface Z coordinate nearest to the given zMax value at the given position or {@link Float#NaN} if not found / less than zMin.
	 * Also returns {@link Float#NaN} if ignoreSlopingSurface is true and the surface angle is >45° (too steep to safely stand on).
	 */
	public float getZ(float x, float y, float zMax, float zMin, int instanceId, boolean ignoreSlopingSurface) {
		CollisionResult closestCollision = getDownwardCollision(x, y, zMax, zMin, instanceId, ignoreSlopingSurface, false);
		return closestCollision == null ? Float.NaN : closestCollision.getContactPoint().z;
	}

	/**
	 * @return The upward unit normal of the surface whose z {@link #getZ(float, float, float, float, int)} returns for the same arguments, or null if
	 *         there is none.
	 */
	public Vector3f getSurfaceNormal(float x, float y, float zMax, float zMin, int instanceId) {
		CollisionResult closestCollision = getDownwardCollision(x, y, zMax, zMin, instanceId, false, true);
		return closestCollision == null ? null : closestCollision.getSurfaceNormal();
	}

	/**
	 * @return The z coordinate of the ground at the given position, no matter how far away it is: the nearest surface below z. A surface above z wins
	 *         only if it's nearer and at most {@value #SURFACE_ABOVE_TOLERANCE} m above, or if nothing is below. {@link Float#NaN} if there's
	 *         no surface.
	 */
	public float getGroundZ(float x, float y, float z, int instanceId) {
		return getGroundZ(x, y, z, instanceId, false);
	}

	/**
	 * Same as {@link #getGroundZ(float, float, float, int)}, but if ignoreSlopingSurface is true, surfaces that are too steep to stand on (>45°) don't
	 * count as ground.
	 */
	public float getGroundZ(float x, float y, float z, int instanceId, boolean ignoreSlopingSurface) {
		float terrainZ = terrain == null ? Float.NaN : terrain.getZ(x, y, ignoreSlopingSurface);
		float belowZ = getNearestSurfaceZ(x, y, z, false, MAX_SURFACE_DISTANCE, terrainZ, instanceId, ignoreSlopingSurface);
		float maxDistanceAbove = Float.isNaN(belowZ) ? MAX_SURFACE_DISTANCE : Math.min(z - belowZ, SURFACE_ABOVE_TOLERANCE);
		float aboveZ = getNearestSurfaceZ(x, y, z, true, maxDistanceAbove, terrainZ, instanceId, ignoreSlopingSurface);
		return Float.isNaN(aboveZ) ? belowZ : aboveZ;
	}

	private float getNearestSurfaceZ(float x, float y, float z, boolean above, float maxDistance, float terrainZ, int instanceId,
		boolean ignoreSlopingSurface) {
		float nearestZ = Float.NaN;
		float terrainDistance = above ? terrainZ - z : z - terrainZ;
		if (terrainDistance >= 0 && terrainDistance <= maxDistance) {
			nearestZ = terrainZ;
			maxDistance = terrainDistance;
		}
		CollisionResults results = CollisionResults.closest(CollisionIntention.PHYSICAL.getId(), instanceId);
		results.setIgnoreSlopingSurface(ignoreSlopingSurface);
		Ray ray = new Ray(new Vector3f(x, y, z), above ? UP : DOWN);
		ray.setLimit(maxDistance);
		collideWith(ray, results);
		CollisionResult closestCollision = results.getClosestCollision();
		return closestCollision == null ? nearestZ : closestCollision.getContactPoint().z;
	}

	private CollisionResult getDownwardCollision(float x, float y, float zMax, float zMin, int instanceId, boolean ignoreSlopingSurface, boolean collectSurfaceNormals) {
		float limit = zMax - zMin;
		if (!Float.isFinite(limit) || limit < 0f || !Float.isFinite(x) || !Float.isFinite(y))
			return null;
		CollisionResults results = CollisionResults.closest(CollisionIntention.PHYSICAL.getId(), instanceId);
		results.setInvalidateSlopingSurface(ignoreSlopingSurface);
		results.setCollectSurfaceNormals(collectSurfaceNormals);
		Ray r = new Ray(new Vector3f(x, y, zMax), DOWN);
		r.setLimit(limit);
		if (terrain != null)
			terrain.collideAtOrigin(r, results);
		collideWith(r, results);
		return results.getClosestCollision();
	}

	public Vector3f getClosestCollision(float x, float y, float z, float targetX, float targetY, float targetZ, boolean atNearGroundZ, int instanceId,
		byte intentions, IgnoreProperties ignoreProperties) {
		Vector3f origin = new Vector3f(x, y, z + COLLISION_CHECK_Z_OFFSET);
		CollisionResult closestCollision = getCollisions(origin, targetX, targetY, targetZ + COLLISION_CHECK_Z_OFFSET, instanceId, intentions, ignoreProperties, true).getClosestCollision();
		if (closestCollision == null) {
			Vector3f end = new Vector3f(targetX, targetY, targetZ);
			if (atNearGroundZ) {
				float geoZ = getZ(end.x, end.y, end.z + COLLISION_CHECK_Z_OFFSET, end.z - COLLISION_CHECK_Z_OFFSET * 2, instanceId);
				if (!Float.isNaN(geoZ))
					end.z = geoZ;
			}
			return end;
		} else if (closestCollision.getDistance() <= COLLISION_BOUND_OFFSET + 0.05f) { // avoid climbing steep hills or passing through walls
			return new Vector3f(x, y, z);
		}
		Vector3f contactPoint = closestCollision.getContactPoint();
		Vector3f dir = contactPoint.subtract(origin).normalizeLocal();
		contactPoint.subtractLocal(dir.multLocal(COLLISION_BOUND_OFFSET)); // set contact point back for proper ground calculation
		if (atNearGroundZ) {
			float geoZ = getZ(contactPoint.x, contactPoint.y, contactPoint.z, contactPoint.z - COLLISION_CHECK_Z_OFFSET * 3, instanceId);
			if (!Float.isNaN(geoZ)) {
				contactPoint.z = geoZ;
				return contactPoint;
			}
		}
		contactPoint.z -= COLLISION_CHECK_Z_OFFSET;
		return contactPoint;
	}

	public Vector3f findMovementCollision(Vector3f origin, float targetX, float targetY, int instanceId, byte intentions, IgnoreProperties ignoreProperties) {
		float dx = targetX - origin.x;
		float dy = targetY - origin.y;
		float totalDist = (float) Math.sqrt((double) dx * dx + (double) dy * dy);
		if (!(totalDist > 0f) || !Float.isFinite(totalDist))
			return origin;

		float dirX = dx / totalDist;
		float dirY = dy / totalDist;
		Vector3f rayOrigin = new Vector3f();
		Ray ray = new Ray(rayOrigin, new Vector3f(dirX, dirY, 0f));

		float startX = origin.x;
		float startY = origin.y;
		float startZ = origin.z;
		float prevX = startX;
		float prevY = startY;
		float prevZ = startZ;
		float currX = startX;
		float currY = startY;
		float currZ = startZ;
		float traveled = 0f;

		while (traveled < totalDist) {
			float remaining = totalDist - traveled;
			float step = Math.min(COLLISION_CHECK_Z_OFFSET, remaining);
			float nextTraveled = traveled + step;
			if (nextTraveled <= traveled)
				break;
			boolean lastStep = nextTraveled >= totalDist;
			float nextX = lastStep ? targetX : startX + dirX * nextTraveled;
			float nextY = lastStep ? targetY : startY + dirY * nextTraveled;
			float rayZ = currZ + COLLISION_CHECK_Z_OFFSET;

			boolean reachesTarget = lastStep || remaining <= step + STEP_OVERLAP_EPSILON;
			float rayLimit = reachesTarget ? remaining : step + STEP_OVERLAP_EPSILON;
			float rayEndX = reachesTarget ? targetX : currX + dirX * rayLimit;
			float rayEndY = reachesTarget ? targetY : currY + dirY * rayLimit;

			rayOrigin.set(currX, currY, rayZ);
			ray.setLimit(rayLimit);
			CollisionResult closestCollision = getHorizontalMovementCollision(ray, rayEndX, rayEndY, instanceId, intentions, ignoreProperties);
			if (closestCollision != null) {
				float backoff = computeGrazingBackoff(dirX, dirY, closestCollision);
				float stopDist = traveled + closestCollision.getDistance() - backoff;
				if (stopDist <= MIN_MOVEMENT_EPSILON)
					return origin.set(startX, startY, startZ);

				float backX = startX + dirX * stopDist;
				float backY = startY + dirY * stopDist;
				float refZ = currZ;
				if (stopDist < traveled) {
					// backoff <= 1.0m guarantees stopDist stays inside [traveled - 1.0m, traveled]
					float alpha = Math.clamp((stopDist - (traveled - COLLISION_CHECK_Z_OFFSET)) / COLLISION_CHECK_Z_OFFSET, 0f, 1f);
					refZ = prevZ + (currZ - prevZ) * alpha;
				}
				float zMax = refZ + COLLISION_CHECK_Z_OFFSET;
				float geoZ = getZ(backX, backY, zMax, zMax - COLLISION_CHECK_Z_OFFSET * 2.5f, instanceId, true);
				if (!Float.isNaN(geoZ))
					return origin.set(backX, backY, geoZ);

				if (stopDist < traveled)
					return origin.set(prevX, prevY, prevZ);
				return origin.set(currX, currY, currZ);
			}

			float geoZ = getZ(nextX, nextY, rayZ, rayZ - COLLISION_CHECK_Z_OFFSET * 2.5f, instanceId, true);
			if (Float.isNaN(geoZ))
				return origin.set(currX, currY, currZ);

			prevX = currX;
			prevY = currY;
			prevZ = currZ;
			currX = nextX;
			currY = nextY;
			currZ = geoZ;
			if (lastStep)
				break;
			traveled = nextTraveled;
		}
		return origin.set(currX, currY, currZ);
	}

	private CollisionResult getHorizontalMovementCollision(Ray r, float targetX, float targetY, int instanceId, byte intentions, IgnoreProperties ignoreProperties) {
		CollisionResults results = CollisionResults.closest(intentions, instanceId, ignoreProperties);
		results.setCollectSurfaceNormals(true);
		if (terrain != null)
			terrain.collide(r, targetX, targetY, results);
		collideWith(r, results);
		return results.getClosestCollision();
	}

	private static float computeGrazingBackoff(float dirX, float dirY, CollisionResult collision) {
		Vector3f normal = collision.getSurfaceNormal();
		if (normal == null)
			return COLLISION_BOUND_OFFSET;
		float horizLenSq = normal.x * normal.x + normal.y * normal.y;
		if (!(horizLenSq >= 0.0001f))
			return COLLISION_BOUND_OFFSET;
		// Project normal onto XY so sloped walls/cliffs scale by horizontal approach angle, not vertical tilt
		float sinAngle = Math.abs(dirX * normal.x + dirY * normal.y) / (float) Math.sqrt(horizLenSq);
		float clampedSin = Math.clamp(sinAngle, 1f / MAX_GRAZING_BACKOFF_MULTIPLIER, 1f);
		return COLLISION_BOUND_OFFSET / clampedSin;
	}

	public CollisionResults getCollisions(float x, float y, float z, float targetX, float targetY, float targetZ, int instanceId, byte intentions, IgnoreProperties ignoreProperties) {
		return getCollisions(new Vector3f(x, y, z), targetX, targetY, targetZ, instanceId, intentions, ignoreProperties);
	}

	public CollisionResults getCollisions(Vector3f origin, float targetX, float targetY, float targetZ, int instanceId, byte intentions, IgnoreProperties ignoreProperties) {
		return getCollisions(origin, targetX, targetY, targetZ, instanceId, intentions, ignoreProperties, false);
	}

	private CollisionResults getCollisions(Vector3f origin, float targetX, float targetY, float targetZ, int instanceId, byte intentions, IgnoreProperties ignoreProperties, boolean closestOnly) {
		CollisionResults results = closestOnly ? CollisionResults.closest(intentions, instanceId, ignoreProperties) : new CollisionResults(intentions, instanceId, ignoreProperties);
		Vector3f direction = new Vector3f(targetX, targetY, targetZ).subtractLocal(origin);
		float limit = direction.length();
		if (!Float.isFinite(limit) || limit <= 0f)
			return results;
		Ray r = new Ray(origin, direction.divideLocal(limit));
		r.setLimit(limit);
		if (terrain != null && (intentions & CollisionIntention.PHYSICAL.getId()) != 0)
			terrain.collide(r, targetX, targetY, results);
		collideWith(r, results);
		return results;
	}

	public boolean hasCollision(float x, float y, float z, float targetX, float targetY, float targetZ, int instanceId, byte intentions,
		IgnoreProperties ignoreProperties) {
		Vector3f origin = new Vector3f(x, y, z);
		Vector3f direction = new Vector3f(targetX, targetY, targetZ).subtractLocal(origin);
		float limit = direction.length();
		if (!Float.isFinite(limit) || limit <= 0f)
			return false;
		Ray r = new Ray(origin, direction.divideLocal(limit));
		r.setLimit(limit);
		if (terrain != null && (intentions & CollisionIntention.PHYSICAL.getId()) != 0 && terrain.collide(r, targetX, targetY, null))
			return true;
		CollisionResults results = new CollisionResults(intentions, instanceId, true, ignoreProperties);
		return collideWith(r, results) != 0;
	}

	/**
	 * Checks the view from top to top and from center to center, so low cover does not block it. The result is the same in both directions, otherwise
	 * one side could attack the other without being attacked back.
	 *
	 * @return True if at least one of both lines is unobstructed.
	 */
	public boolean canSee(Body a, Body b, int instanceId, IgnoreProperties ignoreProperties) {
		if (!PositionUtil.isInRange(a.x, a.y, a.z, b.x, b.y, b.z, 80))
			return false;
		byte intentions = CollisionIntention.CANT_SEE_COLLISIONS.getId();
		return !hasCollision(a.x, a.y, a.topZ(), b.x, b.y, b.topZ(), instanceId, intentions, ignoreProperties)
			|| !hasCollision(a.x, a.y, a.centerZ(), b.x, b.y, b.centerZ(), instanceId, intentions, ignoreProperties);
	}

	/**
	 * Indexes the surface and pass-by materials of all loaded meshes. Must be called once after all geometries have been attached.
	 */
	public void indexMeshMaterials() {
		meshMaterialIds.clear();
		materialBoundsByChunk.clear();
		passByMaterialGeometries.clear();
		BoundingBox scratch = new BoundingBox();
		getGeometries().forEach(geometry -> {
			int materialId = geometry.getMaterialId();
			if (isPassByMaterial(materialId)) {
				passByMaterialGeometries.add(new PassByMaterial(geometry, geometry.computeWorldBound(new BoundingBox())));
				return;
			}
			if (materialId == 0)
				return;
			BoundingBox box = geometry.computeWorldBound(scratch);
			meshMaterialIds.set(materialId);
			MaterialBounds bounds = new MaterialBounds(materialId, box.getCenterX() - box.getXExtent(), box.getCenterY() - box.getYExtent(),
				box.getCenterZ() - box.getZExtent() - GROUND_STEP_UP_HEIGHT - MATERIAL_SURFACE_Z_TOLERANCE, box.getCenterX() + box.getXExtent(),
				box.getCenterY() + box.getYExtent(), box.getCenterZ() + box.getZExtent() + MATERIAL_SURFACE_Z_TOLERANCE);
			for (int chunkX = toChunk(bounds.minX); chunkX <= toChunk(bounds.maxX); chunkX++) {
				for (int chunkY = toChunk(bounds.minY); chunkY <= toChunk(bounds.maxY); chunkY++)
					materialBoundsByChunk.computeIfAbsent(toChunkId(chunkX, chunkY), _ -> new ArrayList<>()).add(bounds);
			}
		});
	}

	private static int toChunk(float coordinate) {
		return (int) Math.floor(coordinate / MATERIAL_CHUNK_SIZE);
	}

	private static int toChunkId(int chunkX, int chunkY) {
		return chunkX << 16 | chunkY & 0xFFFF;
	}

	/**
	 * @return True if a terrain or mesh surface material matching the filter may be found at the given position. If this returns false,
	 *         {@link #getMaterialAt(float, float, float, int)} cannot return such a material, so it's a cheap pre-check.
	 */
	public boolean mayHaveMaterialAt(float x, float y, float z, IntPredicate materialFilter) {
		if (terrain != null) {
			int terrainMaterialId = terrain.getTerrainMaterialAt(x, y);
			if (terrainMaterialId != 0 && materialFilter.test(terrainMaterialId))
				return true;
		}
		if (materialBoundsByChunk.isEmpty())
			return false;
		List<MaterialBounds> boundsInChunk = materialBoundsByChunk.get(toChunkId(toChunk(x), toChunk(y)));
		if (boundsInChunk != null) {
			for (MaterialBounds bounds : boundsInChunk) {
				if (bounds.contains(x, y, z) && materialFilter.test(bounds.materialId))
					return true;
			}
		}
		return false;
	}

	/**
	 * @return True if a terrain or mesh surface of this map has a material matching the filter.
	 */
	public boolean hasMaterial(IntPredicate materialFilter) {
		return terrain != null && terrain.materialIds().anyMatch(materialFilter) || meshMaterialIds.stream().anyMatch(materialFilter);
	}

	private record PassByMaterial(Geometry geometry, BoundingBox bound) {}

	private record MaterialBounds(int materialId, float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {

		boolean contains(float x, float y, float z) {
			return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
		}
	}

	/**
	 * Finds the material of the surface a creature at the given position stands on. Candidates are the terrain and all physical or material mesh
	 * surfaces less than {@value #MATERIAL_SURFACE_Z_TOLERANCE} m above or below the position. The nearest surface below wins, a surface above wins
	 * only if it's at most {@value #SURFACE_ABOVE_TOLERANCE} m above or nothing is below. Surfaces without a material compete too, so a
	 * floor shadows lava below it. The {@link #NO_BREATHING_MATERIAL_ID no breathing} terrain material is a candidate at any depth below it.<br>
	 * Before that, the position is lifted onto the ground it stands in, which is the nearest surface below the position plus
	 * {@value #GROUND_STEP_UP_HEIGHT} m (material surfaces like lava count as ground here), so feet sunk into lava are in lava. A position with no
	 * surface below at all (fallen through the terrain) is lifted onto the surface above.<br>
	 * Unlike retail, the terrain candidate is at the terrain height at the position. Retail compares with the height of the cell's corner point, so
	 * on slopes steeper than about 35° the far part of each 2 m cell is 2 m or more off that height and its material is lost: lava that is
	 * visibly there doesn't burn in patches, while ground right next to lava below it does.<br>
	 * Unlike retail's, our geo data also has visible skill material surfaces without collision (e.g. lava without an invisible collidable copy),
	 * model instances with a non-uniform scale and the Kaldor lava (mat_Medium_lava_LDF5), so lava that is visibly there burns. Retail's server
	 * geo has none of them. To match retail, drop them in the geo builder.
	 * 
	 * @return The material ID of the chosen surface or 0 if there's none or it has no material.
	 */
	public int getMaterialAt(float x, float y, float z, int instanceId) {
		float terrainZ = terrain == null ? Float.NaN : terrain.getZ(x, y);
		CollisionResults meshCollisions = new CollisionResults(MATERIAL_SURFACE_INTENTIONS, instanceId);
		Ray ray = new Ray(new Vector3f(x, y, z + GROUND_STEP_UP_HEIGHT + MATERIAL_SURFACE_Z_TOLERANCE), DOWN);
		ray.setLimit(GROUND_STEP_UP_HEIGHT + 2 * MATERIAL_SURFACE_Z_TOLERANCE);
		collideWith(ray, meshCollisions);

		float groundTestZ = z + GROUND_STEP_UP_HEIGHT;
		float groundZ = Float.NaN, groundRank = Float.POSITIVE_INFINITY;
		if (!Float.isNaN(terrainZ)) {
			groundZ = terrainZ;
			groundRank = rankMaterialSurface(groundTestZ - terrainZ);
		}
		for (CollisionResult collision : meshCollisions) {
			if (isPassByMaterial(collision.getGeometry().getMaterialId()))
				continue;
			float surfaceZ = collision.getContactPoint().getZ();
			float rank = rankMaterialSurface(groundTestZ - surfaceZ);
			if (rank < groundRank) {
				groundRank = rank;
				groundZ = surfaceZ;
			}
		}
		if (groundZ > z && (groundRank < SURFACE_ABOVE_RANK || !hasSurfaceBelow(x, y, z - MATERIAL_SURFACE_Z_TOLERANCE, instanceId)))
			z = groundZ;

		int materialId = 0;
		float bestRank = Float.POSITIVE_INFINITY;
		if (!Float.isNaN(terrainZ)) {
			int terrainMaterialId = terrain.getTerrainMaterialAt(x, y);
			float zDiff = z - terrainZ;
			if (Math.abs(zDiff) < MATERIAL_SURFACE_Z_TOLERANCE || terrainMaterialId == NO_BREATHING_MATERIAL_ID && zDiff < 0) {
				bestRank = rankMaterialSurface(zDiff);
				materialId = terrainMaterialId;
			}
		}
		for (CollisionResult collision : meshCollisions) {
			int meshMaterialId = collision.getGeometry().getMaterialId();
			if (isPassByMaterial(meshMaterialId))
				continue;
			float zDiff = z - collision.getContactPoint().getZ();
			if (Math.abs(zDiff) < MATERIAL_SURFACE_Z_TOLERANCE) {
				float rank = rankMaterialSurface(zDiff);
				if (rank < bestRank) {
					bestRank = rank;
					materialId = meshMaterialId;
				}
			}
		}
		return materialId;
	}

	/**
	 * Fortress shields (11, 13) and the abyss start area and core fields (14-16) are shells around a volume. They act when something passes through
	 * them (see {@link #findPassByMaterialGeometry}), not as surfaces to stand on, so they neither provide nor shadow a surface material.<br>
	 * Retail's surface lookup doesn't skip them, so where such a shell is the nearest surface within 2 m below the feet (standing or gliding on it,
	 * or where it crosses the ground) its skill is applied every few seconds without any race check, even to the race the field protects. We skip
	 * them to keep one rule per material.
	 */
	public static boolean isPassByMaterial(int materialId) {
		return materialId == 11 || materialId >= 13 && materialId <= 16;
	}

	/**
	 * @return True if this map has meshes with a {@link #isPassByMaterial pass-by material}.
	 */
	public boolean hasPassByMaterials() {
		return !passByMaterialGeometries.isEmpty();
	}

	/**
	 * @return The first mesh with a {@link #isPassByMaterial pass-by material} which the way from the first to the second position passes through or
	 *         null. Ways shorter than {@value #MIN_PASS_BY_DISTANCE} m pass through nothing.
	 */
	public Geometry findPassByMaterialGeometry(float x, float y, float z, float targetX, float targetY, float targetZ) {
		if (passByMaterialGeometries.isEmpty())
			return null;
		Vector3f origin = new Vector3f(x, y, z);
		Vector3f direction = new Vector3f(targetX, targetY, targetZ).subtractLocal(origin);
		float distance = direction.length();
		if (!Float.isFinite(distance) || distance < MIN_PASS_BY_DISTANCE)
			return null;
		Ray ray = new Ray(origin, direction.divideLocal(distance));
		ray.setLimit(distance);
		CollisionResults results = CollisionResults.closest(CollisionIntention.MATERIAL.getId(), 1);
		for (PassByMaterial passBy : passByMaterialGeometries) {
			long clip = passBy.bound.clipRay(ray);
			if (clip >= 0L)
				passBy.geometry.collideWithClipped(ray, Float.intBitsToFloat((int) (clip >>> 32)), Float.intBitsToFloat((int) clip), results);
		}
		CollisionResult closest = results.getClosestCollision();
		return closest == null ? null : closest.getGeometry();
	}

	/**
	 * @param zDiff
	 *          z of the position minus z of the surface
	 * @return The rank of the surface for {@link #getMaterialAt(float, float, float, int)}, lower is better.
	 */
	private static float rankMaterialSurface(float zDiff) {
		if (zDiff >= 0)
			return zDiff;
		return -zDiff <= SURFACE_ABOVE_TOLERANCE ? -zDiff : SURFACE_ABOVE_RANK - zDiff;
	}

	private boolean hasSurfaceBelow(float x, float y, float z, int instanceId) {
		CollisionResults results = new CollisionResults(MATERIAL_SURFACE_INTENTIONS, instanceId, true);
		Ray ray = new Ray(new Vector3f(x, y, z), DOWN);
		ray.setLimit(Math.max(z, 0) + 1);
		return collideWith(ray, results) > 0;
	}

	public void spawnPlaceableObject(int instanceId, int staticId) {
		PlaceableNode node = despawnables.get(staticId);
		if (node != null) {
			node.setActive(instanceId, true);
		}
	}

	public void despawnPlaceableObject(int instanceId, int staticId) {
		PlaceableNode node = despawnables.get(staticId);
		if (node != null) {
			node.setActive(instanceId, false);
		}
	}

	public void updateTownToLevel(int townId, int level) {
		List<TownObjectNode> nodes = despawnableTownObjects.get(townId);
		if (nodes != null) {
			for (TownObjectNode townObjectNode : nodes)
				townObjectNode.updateToLevel(level);
		}
	}

	public void setHouseDoorState(int instanceId, int houseAddress, HouseDoorState state) {
		HouseDoorNode houseDoor = despawnableHouseDoors.get(houseAddress);
		if (houseDoor != null)
			houseDoor.setActive(instanceId, state != HouseDoorState.OPEN);
	}

	public void setDoorState(int instanceId, int doorId, boolean open) {
		DoorNode[] doors = despawnableDoors.get(doorId);
		if (doors == null) {
			if (GeoDataConfig.MODE == Mode.ON && !getIgnorableDoorIds().contains(doorId))
				log.warn("No geometry found for door {} in world {}", doorId, mapId);
		} else {
			if (doors[0] != null) {
				doors[0].setActive(instanceId, !open);
			} else {
				log.warn("Door state 1 not available for door {} in world {}", doorId, mapId);
			}
			if (doors[1] != null) {
				doors[1].setActive(instanceId, open);
			} else {
				log.warn("Door state 2 not available for door {} in world {}", doorId, mapId);
			}
		}
	}

	/**
	 * @return The bounds of the door geometry (preferably in closed state) or null if the door has no geometry.
	 */
	public BoundingBox getDoorBounds(int doorId) {
		DoorNode[] doors = despawnableDoors.get(doorId);
		if (doors == null)
			return null;
		DoorNode door = doors[0] != null ? doors[0] : doors[1];
		return door != null && door.getWorldBound() instanceof BoundingBox box ? box : null;
	}

	private Set<Integer> getIgnorableDoorIds() {
		return switch (WorldMapType.getWorld(mapId)) {
			// TODO mesh is excluded on purpose in geobuilder due to incorrect collision data: objects/npc/level_object/idyun_bridge/idyun_bridge_01a.cga
			case RENTUS_BASE, OCCUPIED_RENTUS_BASE -> Set.of(145);
			// all of the following doors have no collision mesh in the game client (you can walk right through them)
			case ABYSSAL_SPLINTER, UNSTABLE_SPLINTER -> Set.of(15, 16, 18, 69);
			case ATURAM_SKY_FORTRESS -> Set.of(128, 138, 308, 307);
			case ESOTERRACE -> Set.of(78);
			case Test_MRT_IDZone -> Set.of(49, 50, 51, 52, 53, 54, 55, 56, 57, 58, 59, 60, 73);
			case RAKSANG_RUINS -> Set.of(219);
			case KAMAR_BATTLEFIELD -> Set.of(5, 144);
			default -> Set.of();
		};
	}

	public Stream<Geometry> getGeometries() {
		return getGeometries(getChildren());
	}

	private static Stream<Geometry> getGeometries(Spatial[] spatials) {
		return Arrays.stream(spatials).mapMulti((child, consumer) -> {
			if (child instanceof Geometry geometry)
				consumer.accept(geometry);
			else if (child instanceof Node node)
				getGeometries(node.getChildren()).forEach(consumer);
		});
	}

	/**
	 * @param z
	 *          bottom of the body
	 */
	public record Body(float x, float y, float z, float height) {

		private float topZ() {
			return z + height;
		}

		private float centerZ() {
			return z + height / 2;
		}
	}
}
