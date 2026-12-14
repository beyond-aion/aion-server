package com.aionemu.gameserver.geoEngine.models;

import com.aionemu.gameserver.geoEngine.collision.CollisionResult;
import com.aionemu.gameserver.geoEngine.collision.CollisionResults;
import com.aionemu.gameserver.geoEngine.math.Ray;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.geoEngine.utils.TempVars;

public class Terrain {

	private static final int HEIGHTMAP_UNIT_SIZE = 2; // distance between points (always 2 m)
	private static final int HEIGHTMAP_MAX_Z_EXCLUSIVE = 2048; // valid z values range from 0 (inclusive) to 2048 (exclusive)

	private int heightmapXSize, heightmapYSize;
	private short[] heightmap;
	private int materialsXSize, materialsYSize;
	private byte[] materials;

	public void setHeightmap(short[] heightmap, int heightmapXSize, int heightmapYSize) {
		if (materials != null && (heightmapXSize < materialsXSize || heightmapYSize < materialsYSize))
			throw new IllegalArgumentException("Terrain heightmap must not be smaller than terrain materials");
		int lengthDiff = heightmap.length - heightmapXSize * heightmapYSize;
		if (lengthDiff != 0)
			throw new IllegalArgumentException("Expected terrain heightmap length differs by " + lengthDiff +  " bytes");
		boolean allSameZValues = heightmap.length > 0;
		for (short z : heightmap) {
			if (z != heightmap[0]) {
				allSameZValues = false;
				break;
			}
		}
		this.heightmap = allSameZValues ? new short[] { heightmap[0] } : heightmap;
		this.heightmapXSize = heightmapXSize;
		this.heightmapYSize = heightmapYSize;
	}

	public void setMaterials(byte[] materials, int materialsXSize, int materialsYSize) {
		if (heightmap != null && (materialsXSize > heightmapXSize || materialsYSize > heightmapYSize))
			throw new IllegalArgumentException("Terrain materials need a terrain heightmap of at least the same size");
		int lengthDiff = materials.length - materialsXSize * materialsYSize;
		if (lengthDiff != 0)
			throw new IllegalArgumentException("Expected terrain materials length differs by " + lengthDiff +  " bytes");
		this.materials = materials;
		this.materialsXSize = materialsXSize;
		this.materialsYSize = materialsYSize;
	}

	public boolean hasHeightmap() {
		return heightmap != null;
	}

	public boolean hasMaterials() {
		return materials != null;
	}

	public boolean collideAtOrigin(Ray r, CollisionResults results) {
		TempVars vars = TempVars.get();
		int cellX = (int) Math.floor(r.origin.x / HEIGHTMAP_UNIT_SIZE);
		int cellY = (int) Math.floor(r.origin.y / HEIGHTMAP_UNIT_SIZE);
		boolean collided = collideCell(cellX, cellY, r, vars, results);
		vars.release();
		return collided;
	}

	public boolean collide(Ray ray, float targetX, float targetY, CollisionResults results) {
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

		int stepX = dx > 0 ? 1 : (dx < 0 ? -1 : 0);
		int stepY = dy > 0 ? 1 : (dy < 0 ? -1 : 0);
		float tDeltaX = stepX != 0 ? Math.abs(HEIGHTMAP_UNIT_SIZE / dx) : Float.POSITIVE_INFINITY;
		float tDeltaY = stepY != 0 ? Math.abs(HEIGHTMAP_UNIT_SIZE / dy) : Float.POSITIVE_INFINITY;
		float tMaxX = stepX != 0 ? ((cellX + (stepX > 0 ? 1 : 0)) * HEIGHTMAP_UNIT_SIZE - startX) / dx : Float.POSITIVE_INFINITY;
		float tMaxY = stepY != 0 ? ((cellY + (stepY > 0 ? 1 : 0)) * HEIGHTMAP_UNIT_SIZE - startY) / dy : Float.POSITIVE_INFINITY;

		boolean onlyFirst = results == null || results.isOnlyFirst();
		boolean collided = false;
		TempVars vars = TempVars.get();
		while (true) {
			if (collideCell(cellX, cellY, ray, vars, results)) {
				collided = true;
				if (onlyFirst)
					break;
			}
			if (cellX == endCellX && cellY == endCellY)
				break;
			if (cellY == endCellY || (cellX != endCellX && tMaxX < tMaxY)) {
				cellX += stepX;
				tMaxX += tDeltaX;
			} else {
				cellY += stepY;
				tMaxY += tDeltaY;
			}
		}
		vars.release();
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
	private boolean collideCell(int xIndexNorth, int yIndexWest, Ray ray, TempVars vars, CollisionResults results) {
		int yIndexEast = yIndexWest + 1;
		float z2 = getZ(xIndexNorth, yIndexEast);
		if (Float.isNaN(z2))
			return false;
		int xIndexSouth = xIndexNorth + 1;
		float z3 = getZ(xIndexSouth, yIndexWest);
		if (Float.isNaN(z3))
			return false;
		float z1 = getZ(xIndexNorth, yIndexWest);
		float z4 = getZ(xIndexSouth, yIndexEast);
		int xNorth = xIndexNorth * HEIGHTMAP_UNIT_SIZE;
		int yWest = yIndexWest * HEIGHTMAP_UNIT_SIZE;
		int yEast = yWest + HEIGHTMAP_UNIT_SIZE;
		int xSouth = xNorth + HEIGHTMAP_UNIT_SIZE;
		Vector3f p1or4 = vars.vect1;
		Vector3f p2 = vars.vect2.set(xNorth, yEast, z2);
		Vector3f p3 = vars.vect3.set(xSouth, yWest, z3);
		boolean collided = false;
		if (!Float.isNaN(z1))
			collided |= collideTriangle(p1or4.set(xNorth, yWest, z1), p2, p3, vars.vect4, ray, results);
		if (!Float.isNaN(z4) && (!collided || results != null && !results.isOnlyFirst()))
			collided |= collideTriangle(p1or4.set(xSouth, yEast, z4), p2, p3, vars.vect4, ray, results);
		return collided;
	}

	private boolean collideTriangle(Vector3f p1or4, Vector3f p2, Vector3f p3, Vector3f contactPoint, Ray ray, CollisionResults results) {
		if (!ray.intersectWhere(p1or4, p2, p3, contactPoint))
			return false;
		float distance = contactPoint.distance(ray.origin);
		if (distance > ray.getLimit())
			return false;
		if (results != null) {
			Vector3f resultPoint = new Vector3f(contactPoint);
			if (results.shouldInvalidateSlopingSurface() && getMaximumZDiff(p1or4, p2, p3) > HEIGHTMAP_UNIT_SIZE) // height diff >2m means >45° elevation
				resultPoint.setZ(Float.NaN);
			results.addCollision(new CollisionResult(resultPoint, distance,
				results.shouldCollectSurfaceNormals() ? CollisionResult.upwardNormal(p1or4, p2, p3) : null));
		}
		return true;
	}

	/**
	 * @param xIndex
	 *          int value of x / {@link #HEIGHTMAP_UNIT_SIZE}
	 * @param yIndex
	 *          int value of y / {@link #HEIGHTMAP_UNIT_SIZE}
	 * @return z value at the given position according to the game logic.<br>
	 *         The game renders n+1 terrain points on the x and y axis to make the max x and y coordinates inclusive instead of exclusive. These
	 *         additional points at (x=terrainXSize,y=*) and (x=*,y=terrainYSize) all have z=0.<br>
	 *         Additionally, any heightmap points at (x=0,y=*) and (x=*,y=0) are ignored and instead overwritten with z=0, so all points on the
	 *         perimeter of the rendered terrain always have z=0.
	 */
	private float getZ(int xIndex, int yIndex) {
		if (xIndex < 0 || yIndex < 0 || xIndex > heightmapXSize || yIndex > heightmapYSize)
			return Float.NaN;
		if (xIndex == 0 || yIndex == 0 || xIndex == heightmapXSize || yIndex == heightmapYSize)
			return 0;
		if (heightmap.length == 1) // simple flat terrain (memory optimized)
			return getZ(0);
		return getZ(yIndex + (xIndex * heightmapYSize));
	}

	/**
	 * @return z value at the given heightmap index
	 */
	private float getZ(int index) {
		return heightmap[index] == -1 ? Float.NaN : Short.toUnsignedInt(heightmap[index]) * HEIGHTMAP_MAX_Z_EXCLUSIVE / (0xFFFF + 1f);
	}

	public int getTerrainMaterialAt(float x, float y) {
		if (materials == null)
			return 0;
		int mat1x = (int) Math.floor(x / HEIGHTMAP_UNIT_SIZE);
		int mat1y = (int) Math.floor(y / HEIGHTMAP_UNIT_SIZE);
		if (mat1x < 0 || mat1y < 0 || mat1x >= materialsXSize - 1 || mat1y >= materialsYSize - 1)
			return 0;
		int mat1Index = mat1y + (mat1x * materialsYSize);
		int mat3Index = mat1Index + materialsYSize;
		boolean inFirstTriangle = (x - mat1x * HEIGHTMAP_UNIT_SIZE) + (y - mat1y * HEIGHTMAP_UNIT_SIZE) <= HEIGHTMAP_UNIT_SIZE;
		if (inFirstTriangle) {
			byte mat = materials[mat1Index];
			if (mat != 0 && mat == materials[mat1Index + 1] && mat == materials[mat3Index])
				return Byte.toUnsignedInt(mat);
		} else {
			byte mat = materials[mat3Index + 1];
			if (mat != 0 && mat == materials[mat3Index] && mat == materials[mat1Index + 1])
				return Byte.toUnsignedInt(mat);
		}
		return 0;
	}

	private float getMaximumZDiff(Vector3f v1, Vector3f v2, Vector3f v3) {
		return Math.max(v1.z, Math.max(v2.z, v3.z)) - Math.min(v1.z, Math.min(v2.z, v3.z));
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
		if (left >= heightmapXSize || bottom >= heightmapYSize)
			return Float.NaN;
		float lowLow = getSample(left, bottom), highLow = getSample(left + 1, bottom);
		float lowHigh = getSample(left, bottom + 1), highHigh = getSample(left + 1, bottom + 1);
		float fractionX = gridX - left, fractionY = gridY - bottom;
		float restX = 1 - fractionX, restY = 1 - fractionY;
		return ((lowLow * restX + highLow * fractionX) * restY + (lowHigh * restX + highHigh * fractionX) * fractionY) * HEIGHTMAP_MAX_Z_EXCLUSIVE / (0xFFFF + 1f);
	}

	private float getSample(int xIndex, int yIndex) {
		// same border rule as getZ: the perimeter is overwritten with 0 (before the hole check), the outer row and column are 0
		if (xIndex == 0 || yIndex == 0 || xIndex == heightmapXSize || yIndex == heightmapYSize)
			return 0;
		short sample = heightmap.length == 1 ? heightmap[0] : heightmap[yIndex + (xIndex * heightmapYSize)];
		return sample == -1 ? Float.NaN : Short.toUnsignedInt(sample) & 0xFFFC;
	}
}
