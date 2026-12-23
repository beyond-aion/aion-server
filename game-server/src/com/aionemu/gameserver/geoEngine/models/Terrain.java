package com.aionemu.gameserver.geoEngine.models;

import java.util.stream.IntStream;

import com.aionemu.gameserver.geoEngine.collision.CollisionResult;
import com.aionemu.gameserver.geoEngine.collision.CollisionResults;
import com.aionemu.gameserver.geoEngine.math.Ray;
import com.aionemu.gameserver.geoEngine.math.Vector3f;

public class Terrain {

	static final int HEIGHTMAP_UNIT_SIZE = 2; // distance between points (always 2 m)
	/** Conservative Z padding for broad-phase culling to avoid missed hits from DDA/float drift */
	private static final double Z_CULL_PADDING = 0.001;

	private TerrainHeightmap heightmap;
	private TerrainMaterials materials;

	public void setHeightmap(short[] heightmap, int heightmapXSize, int heightmapYSize) {
		setHeightmap(TerrainHeightmap.from(heightmap, heightmapXSize, heightmapYSize));
	}

	public synchronized void setHeightmap(TerrainHeightmap heightmap) {
		if (materials != null && (heightmap.xSize < materials.xSize || heightmap.ySize < materials.ySize))
			throw new IllegalArgumentException("Terrain heightmap must not be smaller than terrain materials");
		this.heightmap = heightmap;
	}

	public void setMaterials(byte[] materials, int materialsXSize, int materialsYSize) {
		setMaterials(TerrainMaterials.from(materials, materialsXSize, materialsYSize));
	}

	public synchronized void setMaterials(TerrainMaterials materials) {
		if (heightmap != null && (materials.xSize > heightmap.xSize || materials.ySize > heightmap.ySize))
			throw new IllegalArgumentException("Terrain materials need a terrain heightmap of at least the same size");
		this.materials = materials;
	}

	/**
	 * @return All material IDs (except 0) of this terrain's points.
	 */
	public IntStream materialIds() {
		return materials == null ? IntStream.empty() : materials.materialIds();
	}

	public boolean hasHeightmap() {
		return heightmap != null;
	}

	public boolean hasMaterials() {
		return materials != null;
	}

	public boolean collideAtOrigin(Ray r, CollisionResults results) {
		if (!(r.getLimit() >= 0f))
			return false;
		if (r.direction.x != 0f || r.direction.y != 0f || r.direction.z != -1f) {
			int cellX = (int) Math.floor(r.origin.x / HEIGHTMAP_UNIT_SIZE);
			int cellY = (int) Math.floor(r.origin.y / HEIGHTMAP_UNIT_SIZE);
			return collideCell(cellX, cellY, r, results);
		}
		float x = r.origin.x;
		float y = r.origin.y;
		float gridX = x / HEIGHTMAP_UNIT_SIZE, gridY = y / HEIGHTMAP_UNIT_SIZE;
		int cellX = (int) Math.floor(gridX);
		int cellY = (int) Math.floor(gridY);
		float fx = gridX - cellX;
		float fy = gridY - cellY;
		if (fx + fy == 1f && results != null && !results.isOnlyFirst() && !results.isClosestOnly())
			return collideCell(cellX, cellY, r, results);
		float flatZ = heightmap.getFlatCellZ(cellX, cellY);
		float z, zCorner = 0f, z2 = 0f, z3 = 0f;
		boolean flat = flatZ != Float.NEGATIVE_INFINITY;
		boolean lower = false;
		if (flat) {
			if (Float.isNaN(flatZ))
				return false;
			z = flatZ;
		} else {
			if (heightmap.isCutoutOrOutOfBounds(cellX, cellY))
				return false;
			z2 = heightmap.getZ(cellX, cellY + 1);
			z3 = heightmap.getZ(cellX + 1, cellY);
			if (fx + fy <= 1f) {
				zCorner = heightmap.getZ(cellX, cellY);
				lower = true;
			} else {
				zCorner = heightmap.getZ(cellX + 1, cellY + 1);
			}
			z = lower
				? Math.fma(fy, z2 - zCorner, Math.fma(fx, z3 - zCorner, zCorner))
				: Math.fma(1f - fy, z3 - zCorner, Math.fma(1f - fx, z2 - zCorner, zCorner));
		}
		float distance = r.origin.z - z;
		if (!(distance >= 0f && distance <= r.getLimit()))
			return false;
		if (results != null) {
			if (results.isClosestOnly()) {
				if (results.size() > 0 && distance >= r.getLimit())
					return false;
				if (distance < r.getLimit())
					r.setLimit(distance);
			}
			float resultZ = !flat && results.shouldInvalidateSlopingSurface() && isTooSteep(zCorner, z2, z3) ? Float.NaN : z;
			Vector3f surfaceNormal = null;
			if (results.shouldCollectSurfaceNormals()) {
				surfaceNormal = flat
					? new Vector3f(0f, 0f, 1f)
					: lower
						? new Vector3f(zCorner - z3, zCorner - z2, HEIGHTMAP_UNIT_SIZE).normalizeLocal()
						: new Vector3f(z2 - zCorner, z3 - zCorner, HEIGHTMAP_UNIT_SIZE).normalizeLocal();
			}
			results.addCollision(new CollisionResult(new Vector3f(x, y, resultZ), distance, surfaceNormal));
		}
		return true;
	}

	public boolean collide(Ray ray, float targetX, float targetY, CollisionResults results) {
		if (!(ray.getLimit() >= 0f))
			return false;
		float startX = ray.origin.x;
		float startY = ray.origin.y;
		float dx = targetX - startX;
		float dy = targetY - startY;
		if (!Float.isFinite(dx) || !Float.isFinite(dy))
			return false;
		int cellX = (int) Math.floor(startX / HEIGHTMAP_UNIT_SIZE);
		int cellY = (int) Math.floor(startY / HEIGHTMAP_UNIT_SIZE);
		int endCellX = (int) Math.floor(targetX / HEIGHTMAP_UNIT_SIZE);
		int endCellY = (int) Math.floor(targetY / HEIGHTMAP_UNIT_SIZE);

		if (cellX == endCellX && cellY == endCellY)
			return collideAtOrigin(ray, results);

		int stepX = dx > 0 ? 1 : (dx < 0 ? -1 : 0);
		int stepY = dy > 0 ? 1 : (dy < 0 ? -1 : 0);
		double dirX = ray.direction.x;
		double dirY = ray.direction.y;
		double dirZ = ray.direction.z;
		double dirLenSq = dirX * dirX + dirY * dirY + dirZ * dirZ;
		double limit = ray.getLimit();

		boolean useZBounds = Double.isFinite(limit) && Double.isFinite(dirZ) && dirLenSq > 0d
			&& (stepX == 0 || (stepX > 0 ? dirX > 0d : dirX < 0d))
			&& (stepY == 0 || (stepY > 0 ? dirY > 0d : dirY < 0d));

		double rateX = useZBounds ? dirX : dx;
		double rateY = useZBounds ? dirY : dy;
		double invRateX = stepX != 0 ? 1d / rateX : 0d;
		double invRateY = stepY != 0 ? 1d / rateY : 0d;
		double dirLenD = Math.sqrt(dirLenSq);
		double tEnd = useZBounds ? limit / dirLenD : 1d;

		double tDeltaX = stepX != 0 ? Math.abs(HEIGHTMAP_UNIT_SIZE * invRateX) : Double.POSITIVE_INFINITY;
		double tDeltaY = stepY != 0 ? Math.abs(HEIGHTMAP_UNIT_SIZE * invRateY) : Double.POSITIVE_INFINITY;
		double tMaxX = stepX != 0 ? ((cellX + (stepX > 0 ? 1 : 0)) * HEIGHTMAP_UNIT_SIZE - startX) * invRateX : Double.POSITIVE_INFINITY;
		double tMaxY = stepY != 0 ? ((cellY + (stepY > 0 ? 1 : 0)) * HEIGHTMAP_UNIT_SIZE - startY) * invRateY : Double.POSITIVE_INFINITY;

		double startZ = ray.origin.z;
		boolean horizontal = dirZ == 0d;
		float constMinZ = (float) (startZ - Z_CULL_PADDING);
		float constMaxZ = (float) (startZ + Z_CULL_PADDING);
		double t = 0d;
		int lastCx = Integer.MIN_VALUE;
		int lastCy = Integer.MIN_VALUE;
		int endCx = endCellX >> TerrainHeightmap.COARSE_SHIFT;
		int endCy = endCellY >> TerrainHeightmap.COARSE_SHIFT;

		boolean stopAfterHitCell = results == null || results.isOnlyFirst() || results.isClosestOnly();
		boolean collided = false;
		float dirLen = (float) dirLenD;
		while (true) {
			if (useZBounds && cellX >= 0 && cellY >= 0 && cellX < heightmap.xSize && cellY < heightmap.ySize) {
				int cx = cellX >> TerrainHeightmap.COARSE_SHIFT;
				int cy = cellY >> TerrainHeightmap.COARSE_SHIFT;
				if (cx != lastCx || cy != lastCy) {
					lastCx = cx;
					lastCy = cy;
					if (!horizontal || !heightmap.coarseOverlapsZ(cx, cy, constMinZ, constMaxZ)) {
						double coarseTMaxX = (stepX != 0 && cx != endCx) ? ((cx + (stepX > 0 ? 1 : 0)) * TerrainHeightmap.COARSE_WORLD_SIZE - startX) * invRateX : Double.POSITIVE_INFINITY;
						double coarseTMaxY = (stepY != 0 && cy != endCy) ? ((cy + (stepY > 0 ? 1 : 0)) * TerrainHeightmap.COARSE_WORLD_SIZE - startY) * invRateY : Double.POSITIVE_INFINITY;
						double tCoarseExit = Math.max(t, Math.min(tEnd, Math.min(coarseTMaxX, coarseTMaxY)));
						boolean overlapsZ = !horizontal && heightmap.coarseOverlapsZ(cx, cy,
							(float) (Math.min(startZ + t * dirZ, startZ + tCoarseExit * dirZ) - Z_CULL_PADDING),
							(float) (Math.max(startZ + t * dirZ, startZ + tCoarseExit * dirZ) + Z_CULL_PADDING));
						if (!overlapsZ) {
							if (tCoarseExit >= tEnd || (cx == endCx && cy == endCy))
								break;
							if (coarseTMaxX < coarseTMaxY) {
								int nextX = stepX > 0 ? (cx + 1) * TerrainHeightmap.COARSE_SIZE : cx * TerrainHeightmap.COARSE_SIZE - 1;
								if (stepX > 0 ? nextX > endCellX : nextX < endCellX)
									break;
								cellX = nextX;
								if (stepY != 0) {
									int nextY = (int) Math.floor((startY + coarseTMaxX * rateY) / HEIGHTMAP_UNIT_SIZE);
									if (stepY > 0)
										cellY = Math.clamp(nextY, cellY, Math.min(endCellY, (cy + 1) * TerrainHeightmap.COARSE_SIZE - 1));
									else
										cellY = Math.clamp(nextY, Math.max(endCellY, cy * TerrainHeightmap.COARSE_SIZE), cellY);
								}
								t = coarseTMaxX;
							} else {
								int nextY = stepY > 0 ? (cy + 1) * TerrainHeightmap.COARSE_SIZE : cy * TerrainHeightmap.COARSE_SIZE - 1;
								if (stepY > 0 ? nextY > endCellY : nextY < endCellY)
									break;
								cellY = nextY;
								if (stepX != 0) {
									int nextX = (int) Math.floor((startX + coarseTMaxY * rateX) / HEIGHTMAP_UNIT_SIZE);
									if (stepX > 0)
										cellX = Math.clamp(nextX, cellX, Math.min(endCellX, (cx + 1) * TerrainHeightmap.COARSE_SIZE - 1));
									else
										cellX = Math.clamp(nextX, Math.max(endCellX, cx * TerrainHeightmap.COARSE_SIZE), cellX);
								}
								t = coarseTMaxY;
							}
							tMaxX = stepX != 0 ? ((cellX + (stepX > 0 ? 1 : 0)) * HEIGHTMAP_UNIT_SIZE - startX) * invRateX : Double.POSITIVE_INFINITY;
							tMaxY = stepY != 0 ? ((cellY + (stepY > 0 ? 1 : 0)) * HEIGHTMAP_UNIT_SIZE - startY) * invRateY : Double.POSITIVE_INFINITY;
							continue;
						}
					}
				}
			}

			float rayMinZ = constMinZ;
			float rayMaxZ = constMaxZ;
			if (useZBounds && !horizontal) {
				double nextTX = cellX != endCellX ? tMaxX : Double.POSITIVE_INFINITY;
				double nextTY = cellY != endCellY ? tMaxY : Double.POSITIVE_INFINITY;
				double tExit = Math.max(t, Math.min(tEnd, Math.min(nextTX, nextTY)));
				double z0 = startZ + t * dirZ;
				double z1 = startZ + tExit * dirZ;
				rayMinZ = (float) (Math.min(z0, z1) - Z_CULL_PADDING);
				rayMaxZ = (float) (Math.max(z0, z1) + Z_CULL_PADDING);
			}
			float flatZ = heightmap.getFlatCellZ(cellX, cellY);
			if (flatZ != Float.NEGATIVE_INFINITY) {
				if (!Float.isNaN(flatZ) && (!useZBounds || (rayMaxZ >= flatZ && rayMinZ <= flatZ))) {
					if (collideCellTriangles(cellX, cellY, flatZ, flatZ, flatZ, flatZ, ray, dirLen, results)) {
						collided = true;
						if (stopAfterHitCell)
							break;
					}
				}
			} else if (!heightmap.isCutoutOrOutOfBounds(cellX, cellY)) {
				float z1 = heightmap.getZ(cellX, cellY);
				float z2 = heightmap.getZ(cellX, cellY + 1);
				float z3 = heightmap.getZ(cellX + 1, cellY);
				float z4 = heightmap.getZ(cellX + 1, cellY + 1);
				boolean overlapsZ = true;
				if (useZBounds) {
					float minZ = Math.min(Math.min(z1, z2), Math.min(z3, z4));
					float maxZ = Math.max(Math.max(z1, z2), Math.max(z3, z4));
					overlapsZ = rayMaxZ >= minZ && rayMinZ <= maxZ;
				}
				if (overlapsZ && collideCellTriangles(cellX, cellY, z1, z2, z3, z4, ray, dirLen, results)) {
					collided = true;
					if (stopAfterHitCell)
						break;
				}
			}
			if (cellX == endCellX && cellY == endCellY)
				break;
			if (cellY == endCellY || (cellX != endCellX && tMaxX < tMaxY)) {
				t = tMaxX;
				cellX += stepX;
				tMaxX += tDeltaX;
			} else {
				t = tMaxY;
				cellY += stepY;
				tMaxY += tDeltaY;
			}
			if (useZBounds && t > tEnd)
				break;
		}
		return collided;
	}

	/**
	 * Terrain layout (top view):
	 * <pre>
	 *    y →       p1 - p4 are terrain points around given x/y. Adjacent points are {@value #HEIGHTMAP_UNIT_SIZE} m apart.
	 *  x p1  p2    The game renders terrain faces from (p1, p2, p3) and (p2, p3, p4), so these
	 *  ↓   ◪       faces will be checked against the ray and any found collision points
	 *    p3  p4    within the ray limit will be added to results.
	 * </pre>
	 */
	private boolean collideCell(int xIndexNorth, int yIndexWest, Ray ray, CollisionResults results) {
		float flatZ = heightmap.getFlatCellZ(xIndexNorth, yIndexWest);
		if (flatZ != Float.NEGATIVE_INFINITY)
			return !Float.isNaN(flatZ) && collideCellTriangles(xIndexNorth, yIndexWest, flatZ, flatZ, flatZ, flatZ, ray, ray.direction.length(), results);
		if (heightmap.isCutoutOrOutOfBounds(xIndexNorth, yIndexWest))
			return false;
		float z1 = heightmap.getZ(xIndexNorth, yIndexWest);
		float z2 = heightmap.getZ(xIndexNorth, yIndexWest + 1);
		float z3 = heightmap.getZ(xIndexNorth + 1, yIndexWest);
		float z4 = heightmap.getZ(xIndexNorth + 1, yIndexWest + 1);
		return collideCellTriangles(xIndexNorth, yIndexWest, z1, z2, z3, z4, ray, ray.direction.length(), results);
	}

	private boolean collideCellTriangles(int xIndexNorth, int yIndexWest, float z1, float z2, float z3, float z4, Ray ray, float dirLen, CollisionResults results) {
		float xNorth = xIndexNorth * HEIGHTMAP_UNIT_SIZE;
		float yWest = yIndexWest * HEIGHTMAP_UNIT_SIZE;
		float yEast = yWest + HEIGHTMAP_UNIT_SIZE;
		float xSouth = xNorth + HEIGHTMAP_UNIT_SIZE;
		boolean collided = collideTriangle(xNorth, yWest, z1, xNorth, yEast, z2, xSouth, yWest, z3, ray, dirLen, results);
		if (!collided || results != null && !results.isOnlyFirst())
			collided |= collideTriangle(xSouth, yEast, z4, xNorth, yEast, z2, xSouth, yWest, z3, ray, dirLen, results);
		return collided;
	}

	private boolean collideTriangle(float p1x, float p1y, float p1z, float p2x, float p2y, float p2z, float p3x, float p3y, float p3z, Ray ray, float dirLen,
		CollisionResults results) {
		float t = ray.intersects(p1x, p1y, p1z, p2x, p2y, p2z, p3x, p3y, p3z);
		if (!Float.isFinite(t))
			return false;
		float distance = t * dirLen;
		if (!(distance <= ray.getLimit()))
			return false;
		if (results != null) {
			if (results.isClosestOnly()) {
				if (results.size() > 0 && distance >= ray.getLimit())
					return false;
				if (distance < ray.getLimit())
					ray.setLimit(distance);
			}
			float z = results.shouldInvalidateSlopingSurface() && isTooSteep(p1z, p2z, p3z) ? Float.NaN : ray.origin.z + ray.direction.z * t;
			Vector3f resultPoint = new Vector3f(ray.origin.x + ray.direction.x * t, ray.origin.y + ray.direction.y * t, z);
			results.addCollision(new CollisionResult(resultPoint, distance,
				results.shouldCollectSurfaceNormals() ? CollisionResult.upwardNormal(p1x, p1y, p1z, p2x, p2y, p2z, p3x, p3y, p3z) : null));
		}
		return true;
	}

	/**
	 * @return The terrain surface z at the given position, interpolated on the rendered terrain face, or {@link Float#NaN} if there's no terrain
	 *         (outside of the map or terrain cutout).
	 * @see #collideCell(int, int, Ray, CollisionResults)
	 */
	public float getZ(float x, float y) {
		float gridX = x / HEIGHTMAP_UNIT_SIZE, gridY = y / HEIGHTMAP_UNIT_SIZE;
		int xIndexNorth = (int) Math.floor(gridX);
		int yIndexWest = (int) Math.floor(gridY);
		float flatZ = heightmap.getFlatCellZ(xIndexNorth, yIndexWest);
		if (flatZ != Float.NEGATIVE_INFINITY)
			return flatZ;
		if (heightmap.isCutoutOrOutOfBounds(xIndexNorth, yIndexWest))
			return Float.NaN;
		float fx = gridX - xIndexNorth;
		float fy = gridY - yIndexWest;
		float z2 = heightmap.getZ(xIndexNorth, yIndexWest + 1);
		float z3 = heightmap.getZ(xIndexNorth + 1, yIndexWest);
		if (fx + fy <= 1f) {
			float z1 = heightmap.getZ(xIndexNorth, yIndexWest);
			return Math.fma(fy, z2 - z1, Math.fma(fx, z3 - z1, z1));
		}
		float z4 = heightmap.getZ(xIndexNorth + 1, yIndexWest + 1);
		return Math.fma(1f - fy, z3 - z4, Math.fma(1f - fx, z2 - z4, z4));
	}

	/**
	 * @return The material of the terrain point at the north-west corner of the {@value #HEIGHTMAP_UNIT_SIZE} m cell containing the given position
	 *         (so each point's material covers the cell south-east of it), or 0 if there's none.
	 */
	public int getTerrainMaterialAt(float x, float y) {
		return materials == null ? 0 : materials.getMaterialAt(x, y);
	}

	private static boolean isTooSteep(float zCorner, float z2, float z3) {
		float dz1 = z2 - zCorner;
		float dz2 = z3 - zCorner;
		return dz1 * dz1 + dz2 * dz2 > HEIGHTMAP_UNIT_SIZE * HEIGHTMAP_UNIT_SIZE;
	}

	/**
	 * Height used for navigation cell heights and terrain ground queries:
	 * a 4-corner bilinear blend in a fixed float operation order.
	 * Samples marked as holes give NaN; the perimeter (x = 0 or y = 0) and the extra outer row and column are zero, as in getZ.
	 * The two low bits of each sample hold a cell type, not height, so they are masked out.
	 */
	public float getBilinearZAt(float x, float y) {
		if (!hasHeightmap() || !(x >= 0) || !(y >= 0))
			return Float.NaN;
		float gridX = x * .5f;
		float gridY = y * .5f;
		int left = (int) gridX;
		int bottom = (int) gridY;
		if (left >= heightmap.xSize || bottom >= heightmap.ySize)
			return Float.NaN;
		float lowLow = getSample(left, bottom), highLow = getSample(left + 1, bottom);
		float lowHigh = getSample(left, bottom + 1), highHigh = getSample(left + 1, bottom + 1);
		float fractionX = gridX - left, fractionY = gridY - bottom;
		float restX = 1 - fractionX, restY = 1 - fractionY;
		return ((lowLow * restX + highLow * fractionX) * restY + (lowHigh * restX + highHigh * fractionX) * fractionY) * TerrainHeightmap.Z_SCALE;
	}

	private float getSample(int xIndex, int yIndex) {
		// same border rule as getZ: the perimeter is overwritten with 0 (before the hole check), the outer row and column are 0
		if (xIndex == 0 || yIndex == 0 || xIndex == heightmap.xSize || yIndex == heightmap.ySize)
			return 0;
		int sample = heightmap.getRaw(xIndex, yIndex);
		return sample == 0xFFFF ? Float.NaN : sample & 0xFFFC;
	}
}
