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
import com.aionemu.gameserver.geoEngine.navigation.model.DespawnableType;
import com.aionemu.gameserver.geoEngine.scene.*;
import com.aionemu.gameserver.model.house.HouseDoorState;
import com.aionemu.gameserver.services.event.EventService;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.world.RegionUtil;
import com.aionemu.gameserver.world.WorldMapType;

/**
 * @author Mr. Poke
 */
public class GeoMap extends Node {

	private static final Logger log = LoggerFactory.getLogger(GeoMap.class);
	public static final float COLLISION_CHECK_Z_OFFSET = 1;
	private static final float COLLISION_BOUND_OFFSET = 0.5f;
	/**
	 * A surface more than this above the check point is penalised.
	 */
	private static final float GROUND_ABOVE_TOLERANCE = 0.1f;
	/**
	 * Penalty added to a surface more than {@link #GROUND_ABOVE_TOLERANCE} above the check point.
	 */
	private static final float GROUND_ABOVE_PENALTY = 10000f;
	private static final float MAX_GRAZING_BACKOFF_MULTIPLIER = 2f; // keep COLLISION_BOUND_OFFSET * this <= COLLISION_CHECK_Z_OFFSET (1 step)
	private static final float MIN_MOVEMENT_EPSILON = 0.05f;
	private static final float STEP_OVERLAP_EPSILON = 0.005f;
	private static final int NODE_CHUNK_SIZE = 256;
	private static final Vector3f DOWN = new Vector3f(0, 0, -1);
	public static final int NO_BREATHING_MATERIAL_ID = 10;
	private static final float MATERIAL_SURFACE_Z_TOLERANCE = 2;
	private static final float MATERIAL_SURFACE_ABOVE_TOLERANCE = 0.1f;
	private static final float GROUND_STEP_UP_HEIGHT = 0.5f;
	private static final float SURFACE_ABOVE_RANK = 10000;
	private static final byte MATERIAL_SURFACE_INTENTIONS = (byte) (CollisionIntention.PHYSICAL.getId() | CollisionIntention.MATERIAL.getId());
	private static final float MIN_PASS_BY_DISTANCE = 0.0316f;

	private Terrain terrain;
	private Map<Integer, List<Spatial>> pendingChunks;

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
		if (pendingChunks == null)
			pendingChunks = new HashMap<>();
		float cx, cy;
		if (child instanceof Geometry g) {
			cx = g.getWorldCenterX();
			cy = g.getWorldCenterY();
		} else {
			var wb = ((Node) child).getWorldBound();
			cx = wb.getCenterX();
			cy = wb.getCenterY();
		}
		int chunkId = RegionUtil.get2DRegionId(NODE_CHUNK_SIZE, cx, cy);
		pendingChunks.computeIfAbsent(chunkId, _ -> new ArrayList<>()).add(child);
		return 0;
	}

	@Override
	public void updateModelBound() {
		if (pendingChunks != null) {
			List<Spatial> newChunks = new ArrayList<>();
			BoundingBox scratch = null;
			for (var entry : pendingChunks.entrySet()) {
				ChunkNode chunk = findChunk(entry.getKey());
				boolean rebuildFlatBounds = chunk != null && chunk.childBounds != null;
				if (chunk == null) {
					chunk = new ChunkNode(entry.getKey());
					newChunks.add(chunk);
				}
				chunk.attachChildren(entry.getValue());
				chunk.mergeChildBounds();
				if (rebuildFlatBounds) {
					if (scratch == null)
						scratch = new BoundingBox();
					chunk.buildFlatBounds(scratch);
				}
			}
			attachChildren(newChunks);
			pendingChunks = null;
		}
		mergeChildBounds();
	}

	private ChunkNode findChunk(int chunkId) {
		for (Spatial child : children) {
			if (child instanceof ChunkNode chunk && chunk.chunkId == chunkId)
				return chunk;
		}
		return null;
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

	public Terrain getTerrain() {
		return terrain;
	}

	public int getEntityCount() {
		int count = 0;
		for (Spatial child : children)
			count += ((Node) child).getQuantity();
		if (pendingChunks != null) {
			for (List<Spatial> chunkChildren : pendingChunks.values())
				count += chunkChildren.size();
		}
		return count;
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
	 * Ground height at (x, y) that is closest to checkZ. The candidates are the terrain height, when it lies within maxDistance of
	 * checkZ, and every surface that a vertical ray from checkZ + maxDistance down to checkZ - maxDistance hits at (x, y).
	 * A candidate scores its distance to checkZ. A candidate above checkZ also gets a large penalty when it is more than
	 * {@link #GROUND_ABOVE_TOLERANCE} above. The candidate with the smallest score wins. On equal scores the earlier candidate wins:
	 * the terrain first, then the surfaces in hit order. Siege shields are not ground.
	 *
	 * @return the best height, or {@link Float#NaN} when there is no candidate
	 */
	public float getBestGroundZ(float x, float y, float checkZ, float maxDistance, int instanceId) {
		// Surfaces that let sight through (gratings, bridges) count as ground too, so a physical-only scan is not enough
		CollisionResults results = new CollisionResults((byte) (CollisionIntention.PHYSICAL.getId() | CollisionIntention.PHYSICAL_SEE_THROUGH.getId()), instanceId,
				IgnoreProperties.ANY_RACE);
		Ray r = new Ray(new Vector3f(x, y, checkZ + maxDistance), DOWN);
		r.setLimit(2 * maxDistance);
		collideWith(r, results);

		float best = Float.NaN;
		float bestScore = 0f;
		float terrainHeight = terrain == null ? Float.NaN : terrain.getBilinearZAt(x, y);
		if (!Float.isNaN(terrainHeight) && Math.abs(checkZ - terrainHeight) <= maxDistance) {
			best = terrainHeight;
			bestScore = groundScore(checkZ, terrainHeight);
		}
		for (CollisionResult result : results) {
			float h = result.getContactPoint().z;
			float score = groundScore(checkZ, h);
			if (Float.isNaN(best) || score < bestScore) {
				best = h;
				bestScore = score;
			}
		}
		return best;
	}

	/**
	 * How far a candidate height is from the check height: the distance, plus a penalty when the candidate lies above the check height by
	 * more than the tolerance.
	 */
	private static float groundScore(float checkZ, float height) {
		float d = checkZ - height;
		float score = d;
		if (d < 0) {
			score = -d;
			if (score > GROUND_ABOVE_TOLERANCE)
				score += GROUND_ABOVE_PENALTY;
		}
		return score;
	}

	/**
	 * Nearest hit on the segment from (x, y, z) to (targetX, targetY, targetZ). Unlike {@link #getClosestCollision} there is no z offset
	 * and no step back from the hit. Uses the same collision query as {@link #getCollisions}.
	 *
	 * @return the contact point of the nearest hit, or null when the segment is free
	 */
	public Vector3f getNearestCollisionPoint(float x, float y, float z, float targetX, float targetY, float targetZ, int instanceId, byte intentions,
		IgnoreProperties ignoreProperties) {
		CollisionResult closestCollision = getCollisions(x, y, z, targetX, targetY, targetZ, instanceId, intentions, ignoreProperties).getClosestCollision();
		return closestCollision == null ? null : closestCollision.getContactPoint();
	}

	/**
	 * @return The upward unit normal of the surface whose z {@link #getZ(float, float, float, float, int)} returns for the same arguments, or null if
	 *         there is none.
	 */
	public Vector3f getSurfaceNormal(float x, float y, float zMax, float zMin, int instanceId) {
		CollisionResult closestCollision = getDownwardCollision(x, y, zMax, zMin, instanceId, false, true);
		return closestCollision == null ? null : closestCollision.getSurfaceNormal();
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

	public boolean canSee(float x, float y, float z, float targetX, float targetY, float targetZ, int instanceId, IgnoreProperties ignoreProperties) {
		return PositionUtil.isInRange(x, y, z, targetX, targetY, targetZ, 80)
			&& !hasCollision(x, y, z, targetX, targetY, targetZ, instanceId, CollisionIntention.CANT_SEE_COLLISIONS.getId(), ignoreProperties);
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
		for (Spatial child : children) {
			if (child instanceof ChunkNode chunk)
				chunk.buildFlatBounds(scratch);
		}
	}

	private static int toChunk(float coordinate) {
		return (int) Math.floor(coordinate / NODE_CHUNK_SIZE);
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

	private static final class ChunkNode extends Node {

		private final int chunkId;
		private float[] childBounds;
		private byte[] childIntentions;

		private ChunkNode(int chunkId) {
			super("");
			this.chunkId = chunkId;
		}

		@Override
		public int attachChild(Spatial child) {
			collisionIntentions = CollisionIntention.ALL.getId();
			childBounds = null;
			childIntentions = null;
			return super.attachChild(child);
		}

		@Override
		public void attachChildren(List<Spatial> newChildren) {
			if (!newChildren.isEmpty()) {
				collisionIntentions = CollisionIntention.ALL.getId();
				childBounds = null;
				childIntentions = null;
			}
			super.attachChildren(newChildren);
		}

		private void buildFlatBounds(BoundingBox scratch) {
			int n = children.length;
			if (n == 0) {
				collisionIntentions = 0;
				return;
			}
			float[] bounds = new float[n * 6];
			byte[] intentions = new byte[n];
			byte combinedIntentions = 0;
			for (int i = 0, off = 0; i < n; i++, off += 6) {
				Spatial child = children[i];
				byte childIntention = child.getCollisionIntentions();
				intentions[i] = childIntention;
				combinedIntentions |= childIntention;
				BoundingBox box = null;
				if (child instanceof Geometry g) {
					box = g.computeWorldBound(scratch);
				} else if (child instanceof Node node && node.getWorldBound() instanceof BoundingBox nb) {
					box = nb;
				}
				if (box != null) {
					bounds[off] = box.getCenterX() - box.getXExtent();
					bounds[off + 1] = box.getCenterY() - box.getYExtent();
					bounds[off + 2] = box.getCenterZ() - box.getZExtent();
					bounds[off + 3] = box.getCenterX() + box.getXExtent();
					bounds[off + 4] = box.getCenterY() + box.getYExtent();
					bounds[off + 5] = box.getCenterZ() + box.getZExtent();
					if (child instanceof Node node && !(child instanceof DoorNode || child instanceof ShieldNode))
						node.clearWorldBound();
				} else {
					bounds[off] = Float.NEGATIVE_INFINITY;
					bounds[off + 1] = Float.NEGATIVE_INFINITY;
					bounds[off + 2] = Float.NEGATIVE_INFINITY;
					bounds[off + 3] = Float.POSITIVE_INFINITY;
					bounds[off + 4] = Float.POSITIVE_INFINITY;
					bounds[off + 5] = Float.POSITIVE_INFINITY;
				}
			}
			collisionIntentions = combinedIntentions;
			childBounds = bounds;
			childIntentions = intentions;
		}

		@Override
		public int collideWith(Collidable other, CollisionResults results) {
			byte req = results.getIntentions();
			if ((getCollisionIntentions() & req) == 0)
				return 0;
			if (!(other instanceof Ray ray))
				return super.collideWith(other, results);
			if (worldBound == null || !worldBound.intersects(ray))
				return 0;
			float[] bounds = childBounds;
			if (bounds == null)
				return collideWithNoBoundCheck(ray, results);
			float limit = ray.getLimit();
			if (!(limit >= 0f))
				return 0;
			float ox = ray.origin.x, oy = ray.origin.y, oz = ray.origin.z;
			float dx = ray.direction.x, dy = ray.direction.y, dz = ray.direction.z;
			float invDx = Math.abs(dx) < Float.MIN_NORMAL ? 0f : 1f / dx;
			float invDy = Math.abs(dy) < Float.MIN_NORMAL ? 0f : 1f / dy;
			float invDz = Math.abs(dz) < Float.MIN_NORMAL ? 0f : 1f / dz;
			byte[] intentions = childIntentions;
			Spatial[] kids = children;
			boolean onlyFirst = results.isOnlyFirst();
			int total = 0;
			for (int i = 0, off = 0, n = kids.length; i < n; i++, off += 6) {
				if ((intentions[i] & req) == 0)
					continue;
				float tMin = 0f, tMax = limit;
				float b0 = bounds[off], b3 = bounds[off + 3];
				if (invDx == 0f) {
					if (!(ox >= b0 && ox <= b3))
						continue;
				} else {
					float t1 = (invDx > 0f ? b0 - ox : b3 - ox) * invDx;
					float t2 = (invDx > 0f ? b3 - ox : b0 - ox) * invDx;
					if (!(t1 <= tMax && t2 >= tMin))
						continue;
					if (t1 > tMin)
						tMin = t1;
					if (t2 < tMax)
						tMax = t2;
				}
				float b1 = bounds[off + 1], b4 = bounds[off + 4];
				if (invDy == 0f) {
					if (!(oy >= b1 && oy <= b4))
						continue;
				} else {
					float t1 = (invDy > 0f ? b1 - oy : b4 - oy) * invDy;
					float t2 = (invDy > 0f ? b4 - oy : b1 - oy) * invDy;
					if (!(t1 <= tMax && t2 >= tMin))
						continue;
					if (t1 > tMin)
						tMin = t1;
					if (t2 < tMax)
						tMax = t2;
				}
				float b2 = bounds[off + 2], b5 = bounds[off + 5];
				if (invDz == 0f) {
					if (!(oz >= b2 && oz <= b5))
						continue;
				} else {
					float t1 = (invDz > 0f ? b2 - oz : b5 - oz) * invDz;
					float t2 = (invDz > 0f ? b5 - oz : b2 - oz) * invDz;
					if (!(t1 <= tMax && t2 >= tMin))
						continue;
					if (t1 > tMin)
						tMin = t1;
					if (t2 < tMax)
						tMax = t2;
				}
				Spatial child = kids[i];
				int hits = child instanceof Geometry g
					? g.collideWithClipped(ray, tMin, tMax, results)
					: ((Node) child).collideWithNoBoundCheck(ray, tMin, tMax, results);
				if (hits > 0) {
					total += hits;
					if (onlyFirst)
						return total;
					limit = ray.limit;
				}
			}
			return total;
		}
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
	 * only if it's at most {@value #MATERIAL_SURFACE_ABOVE_TOLERANCE} m above or nothing is below. Surfaces without a material compete too, so a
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
		return -zDiff <= MATERIAL_SURFACE_ABOVE_TOLERANCE ? -zDiff : SURFACE_ABOVE_RANK - zDiff;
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
	 * Clears the despawnable states of a destroyed instance. Town objects are not listed, they always use instance 1 of their map.
	 */
	public void removeInstance(int instanceId) {
		for (ToggleableNode node : despawnables.values())
			node.setActive(instanceId, false);
		for (ToggleableNode node : despawnableHouseDoors.values())
			node.setActive(instanceId, false);
		for (DoorNode[] doors : despawnableDoors.values()) {
			for (DoorNode door : doors) {
				if (door != null)
					door.setActive(instanceId, false);
			}
		}
	}

	/**
	 * Whether the despawnable with the baked type and id is active for the instance. The rules are those of
	 * {@link DespawnableNode#collideWith}: an event is active when its theme is running, a placeable, house door or door state when its
	 * node is active in the instance. Type and id are the geobuilder's entry type and object id. Unknown ids of objects are not active;
	 * type ids are checked when the navigation file is loaded.
	 */
	public boolean isDespawnableActive(int type, int id, int instanceId) {
		DespawnableType despawnableType = DespawnableType.getById((byte) type);
		return switch (despawnableType) {
			case EVENT -> EventService.getInstance().getEventTheme().getId() == id;
			case PLACEABLE -> {
				ToggleableNode placeable = despawnables.get(id);
				yield placeable != null && placeable.isActive(instanceId);
			}
			case HOUSE_DOOR -> {
				ToggleableNode houseDoor = despawnableHouseDoors.get(id);
				yield houseDoor != null && houseDoor.isActive(instanceId);
			}
			case DOOR_STATE1, DOOR_STATE2 -> {
				DoorNode[] doors = despawnableDoors.get(id);
				DoorNode door = doors == null ? null : doors[despawnableType == DespawnableType.DOOR_STATE1 ? 0 : 1];
				yield door != null && door.isActive(instanceId);
			}
			default -> false;
		};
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
}
