package com.aionemu.gameserver.geoEngine.models;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.Random;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.geoEngine.collision.CollisionIntention;
import com.aionemu.gameserver.geoEngine.collision.CollisionResult;
import com.aionemu.gameserver.geoEngine.collision.CollisionResults;
import com.aionemu.gameserver.geoEngine.math.Ray;
import com.aionemu.gameserver.geoEngine.math.Vector3f;

class TerrainTest {

	private static final float Z_SCALE = 2048f / 65536f;
	private static final Vector3f DOWN = new Vector3f(0, 0, -1);

	@Test
	void heightmapRoundTripMatchesAllTileModes() {
		int xSize = 53; // non-multiple of 8 and 16
		int ySize = 59;
		short[] raw = buildMixedHeightmap(xSize, ySize);
		TerrainHeightmap hm = TerrainHeightmap.from(raw, xSize, ySize);

		for (int x = -1; x <= xSize + 1; x++) {
			for (int y = -1; y <= ySize + 1; y++) {
				float expected = referenceGetZ(raw, xSize, ySize, x, y);
				float actual = hm.getZ(x, y);
				if (Float.isNaN(expected))
					assertTrue(Float.isNaN(actual), "Expected NaN at (" + x + "," + y + ") but got " + actual);
				else
					assertEquals(expected, actual, "Mismatch at (" + x + "," + y + ")");
				assertEquals(referenceIsCutoutOrOutOfBounds(raw, xSize, ySize, x, y), hm.isCutoutOrOutOfBounds(x, y),
					"Cutout mismatch at (" + x + "," + y + ")");
			}
		}
	}

	@Test
	void allFlatAndAllHoleHeightmapsPreservePerimeterRule() {
		int xSize = 20;
		int ySize = 24;
		short[] flat = new short[xSize * ySize];
		Arrays.fill(flat, (short) 12344);
		// Put different garbage on ignored x==0 and y==0 borders
		flat[0] = 999;
		flat[5] = 777;
		TerrainHeightmap flatHm = TerrainHeightmap.from(flat, xSize, ySize);
		assertEquals(0f, flatHm.getZ(0, 0));
		assertEquals(0f, flatHm.getZ(0, 5));
		assertEquals(0f, flatHm.getZ(xSize, 5));
		assertEquals(0f, flatHm.getZ(5, ySize));
		assertEquals(12344 * Z_SCALE, flatHm.getZ(1, 1));
		assertEquals(12344 * Z_SCALE, flatHm.getZ(10, 10));
		assertFalse(flatHm.isCutoutOrOutOfBounds(0, 5));
		assertFalse(flatHm.isCutoutOrOutOfBounds(5, 5));
		assertTrue(Float.isNaN(flatHm.getZ(-1, 5)));
		assertTrue(Float.isNaN(flatHm.getZ(xSize + 1, 5)));

		short[] allHoles = new short[xSize * ySize];
		Arrays.fill(allHoles, (short) (12344 | TerrainHeightmap.CUTOUT_BIT));
		TerrainHeightmap holeHm = TerrainHeightmap.from(allHoles, xSize, ySize);
		assertEquals(0f, holeHm.getZ(0, 5));
		assertEquals(12344 * Z_SCALE, holeHm.getZ(5, 5));
		assertFalse(holeHm.isCutoutOrOutOfBounds(0, 5));
		assertTrue(holeHm.isCutoutOrOutOfBounds(5, 5));
	}

	@Test
	void materialsRoundTripMatchesReferenceIncludingTileBoundaries() {
		int xSize = 53;
		int ySize = 59;
		byte[] raw = new byte[xSize * ySize];
		Random rng = new Random(42);
		// Fill a few regions: flat non-zero tile (0,0), mixed tile (1,1), unsigned byte > 127 in (2,0)
		for (int x = 0; x < 16; x++)
			for (int y = 0; y < 16; y++)
				raw[x * ySize + y] = 7;
		for (int x = 16; x < 34; x++)
			for (int y = 14; y < 34; y++)
				raw[x * ySize + y] = (byte) (rng.nextInt(4) == 0 ? 0 : (1 + rng.nextInt(3)));
		for (int x = 32; x < 48; x++)
			for (int y = 0; y < 16; y++)
				raw[x * ySize + y] = (byte) 200;

		Terrain terrain = new Terrain();
		terrain.setMaterials(raw, xSize, ySize);

		// Check all cell interiors, edges, diagonals, and out-of-bounds
		assertEquals(0, terrain.getTerrainMaterialAt(Float.NaN, 5f));
		assertEquals(0, terrain.getTerrainMaterialAt(5f, Float.NaN));
		assertEquals(0, terrain.getTerrainMaterialAt(Float.NEGATIVE_INFINITY, 5f));
		assertEquals(0, terrain.getTerrainMaterialAt(Float.POSITIVE_INFINITY, 5f));
		for (int x = -2; x <= xSize * 2 + 2; x++) {
			for (int y = -2; y <= ySize * 2 + 2; y++) {
				for (float ox : new float[] { 0f, 0.4f, 1.0f, 1.7f }) {
					for (float oy : new float[] { 0f, 0.4f, 1.0f, 1.7f }) {
						float px = x + ox * 0.5f;
						float py = y + oy * 0.5f;
						int expected = referenceGetMaterialAt(raw, xSize, ySize, px, py);
						int actual = terrain.getTerrainMaterialAt(px, py);
						assertEquals(expected, actual, "Material mismatch at (" + px + "," + py + ")");
					}
				}
			}
		}
	}

	@Test
	void verticalCollideAtOriginAndGetZMatchReference() {
		int xSize = 53;
		int ySize = 59;
		short[] raw = buildMixedHeightmap(xSize, ySize);
		Terrain terrain = new Terrain();
		terrain.setHeightmap(raw, xSize, ySize);

		Random rng = new Random(123);
		for (int i = 0; i < 10_000; i++) {
			float x = -2f + rng.nextFloat() * (xSize * 2 + 4);
			float y = -2f + rng.nextFloat() * (ySize * 2 + 4);
			float zMax = rng.nextFloat() * 1500f;
			float limit = 0.5f + rng.nextFloat() * 1000f;
			boolean invalidateSlope = (i & 1) == 0;

			Ray ray = new Ray(new Vector3f(x, y, zMax), DOWN);
			ray.setLimit(limit);

			CollisionResults actualResults = new CollisionResults(CollisionIntention.PHYSICAL.getId(), 1);
			actualResults.setInvalidateSlopingSurface(invalidateSlope);
			boolean actualHit = terrain.collideAtOrigin(ray, actualResults);

			CollisionResults expectedResults = new CollisionResults(CollisionIntention.PHYSICAL.getId(), 1);
			expectedResults.setInvalidateSlopingSurface(invalidateSlope);
			boolean expectedHit = referenceCollideCell(raw, xSize, ySize, (int) Math.floor(x / 2f), (int) Math.floor(y / 2f), ray, expectedResults);

			assertEquals(expectedHit, actualHit, "Hit mismatch at (" + x + "," + y + ") zMax=" + zMax + " limit=" + limit);
			if (expectedHit) {
				CollisionResult exp = expectedResults.getClosestCollision();
				CollisionResult act = actualResults.getClosestCollision();
				assertNotNull(act);
				assertEquals(exp.getDistance(), act.getDistance(), 1e-3f, "Distance mismatch at (" + x + "," + y + ")");
				if (Float.isNaN(exp.getContactPoint().z))
					assertTrue(Float.isNaN(act.getContactPoint().z), "Expected NaN slope at (" + x + "," + y + ")");
				else
					assertEquals(exp.getContactPoint().z, act.getContactPoint().z, 1e-3f, "Z mismatch at (" + x + "," + y + ")");
			}

			// Also verify direct getZ(x, y)
			Ray fullDown = new Ray(new Vector3f(x, y, 2100f), DOWN);
			fullDown.setLimit(2200f);
			CollisionResults fullExp = new CollisionResults(CollisionIntention.PHYSICAL.getId(), 1);
			boolean fullHit = referenceCollideCell(raw, xSize, ySize, (int) Math.floor(x / 2f), (int) Math.floor(y / 2f), fullDown, fullExp);
			float actualZ = terrain.getZ(x, y);
			if (!fullHit)
				assertTrue(Float.isNaN(actualZ), "Expected NaN getZ at (" + x + "," + y + ") but got " + actualZ);
			else
				assertEquals(fullExp.getClosestCollision().getContactPoint().z, actualZ, 1e-3f, "getZ mismatch at (" + x + "," + y + ")");
		}
	}

	@Test
	void rayCollideWithCoarseSkippingMatchesReference() {
		int xSize = 53;
		int ySize = 59;
		short[] raw = buildMixedHeightmap(xSize, ySize);
		Terrain terrain = new Terrain();
		terrain.setHeightmap(raw, xSize, ySize);

		Random rng = new Random(999);
		for (int i = 0; i < 10_000; i++) {
			float sx = -4f + rng.nextFloat() * (xSize * 2 + 8);
			float sy = -4f + rng.nextFloat() * (ySize * 2 + 8);
			float sz = rng.nextFloat() * 1400f;
			float tx = -4f + rng.nextFloat() * (xSize * 2 + 8);
			float ty = -4f + rng.nextFloat() * (ySize * 2 + 8);
			float tz = rng.nextFloat() * 1400f;

			Vector3f origin = new Vector3f(sx, sy, sz);
			Vector3f target = new Vector3f(tx, ty, tz);
			float dist = origin.distance(target);
			if (dist < 1e-4f)
				continue;
			Vector3f dir = target.subtract(origin).normalizeLocal();
			Ray ray = new Ray(origin, dir);
			ray.setLimit(dist);

			boolean onlyFirst = (i % 3) == 1;
			boolean closestOnly = (i % 3) == 2;
			CollisionResults expected = new CollisionResults(CollisionIntention.PHYSICAL.getId(), 1, onlyFirst, null);
			CollisionResults actual = closestOnly ? CollisionResults.closest(CollisionIntention.PHYSICAL.getId(), 1)
				: new CollisionResults(CollisionIntention.PHYSICAL.getId(), 1, onlyFirst, null);

			boolean expHit = referenceCollide(raw, xSize, ySize, ray, tx, ty, expected);
			Ray actualRay = closestOnly ? ray.clone() : ray;
			if (closestOnly)
				actualRay.setLimit(ray.getLimit());
			boolean actHit = terrain.collide(actualRay, tx, ty, actual);

			assertEquals(expHit, actHit, "Ray hit mismatch #" + i + " from " + origin + " to " + target);
			if (expHit && !onlyFirst) {
				assertEquals(expected.getClosestCollision().getDistance(), actual.getClosestCollision().getDistance(), 1e-2f,
					"Closest collision distance mismatch #" + i);
				if (closestOnly)
					assertEquals(actual.getClosestCollision().getDistance(), actualRay.getLimit(), 1e-5f);
			}
		}
	}

	@Test
	void collideHandlesMismatchedRayLimitAndLargeMapDdaPrecision() {
		int size = 1025; // 2050m x 2050m
		short[] raw = new short[size * size];
		Arrays.fill(raw, (short) 16000); // z = 500.0
		// Place a high spike off to the side of the ray in every coarse tile along cy = 0 (y = 28m, off y ∈ [10, 22])
		// so tileMeta != null and coarseOverlapsZ stays true across all ~1020 fine DDA steps without coarse-skip resets
		for (int cx = 0; cx < size / 16; cx++)
			raw[(cx * 16 + 8) * size + 14] = (short) 50000; // z = 1562.5
		Terrain terrain = new Terrain();
		terrain.setHeightmap(raw, size, size);

		// Long grazing ray across >1000 fine cells (dx != dy) descending steeply toward the flat plane at z=500
		Vector3f origin = new Vector3f(4f, 10f, 1500f);
		Vector3f target = new Vector3f(2044f, 22f, 499.99f);
		float dist = origin.distance(target);
		Vector3f dir = target.subtract(origin).normalizeLocal();
		Ray ray = new Ray(origin, dir);
		ray.setLimit(dist);
		CollisionResults results = new CollisionResults(CollisionIntention.PHYSICAL.getId(), 1);
		assertTrue(terrain.collide(ray, target.x, target.y, results));
		assertNotNull(results.getClosestCollision());
		assertEquals(500f, results.getClosestCollision().getContactPoint().z, 0.05f);

		// Oversized infinite ray limit (useZBounds = false fallback)
		Ray infLimitRay = new Ray(origin, dir);
		infLimitRay.setLimit(Float.POSITIVE_INFINITY);
		CollisionResults infResults = new CollisionResults(CollisionIntention.PHYSICAL.getId(), 1);
		assertTrue(terrain.collide(infLimitRay, target.x, target.y, infResults));
		assertNotNull(infResults.getClosestCollision());

		// Oversized finite ray limit (useZBounds = true while limit != origin.distance(target))
		Ray finiteOversizedRay = new Ray(origin, dir);
		finiteOversizedRay.setLimit(dist * 2f);
		CollisionResults finiteOversizedResults = new CollisionResults(CollisionIntention.PHYSICAL.getId(), 1);
		assertTrue(terrain.collide(finiteOversizedRay, target.x, target.y, finiteOversizedResults));
		assertNotNull(finiteOversizedResults.getClosestCollision());

		// Shortened ray limit (smaller than distance to target) must still hit earlier terrain along the ray
		Vector3f shortOrigin = new Vector3f(4f, 10f, 510f);
		Vector3f farTarget = new Vector3f(2044f, 22f, 0f);
		Vector3f shortDir = farTarget.subtract(shortOrigin).normalizeLocal();
		Ray shortenedRay = new Ray(shortOrigin, shortDir);
		shortenedRay.setLimit(100f); // hits z=500 around distance ~40m, well before farTarget
		CollisionResults shortenedResults = new CollisionResults(CollisionIntention.PHYSICAL.getId(), 1);
		assertTrue(terrain.collide(shortenedRay, farTarget.x, farTarget.y, shortenedResults));
		assertNotNull(shortenedResults.getClosestCollision());

		// Steep downward ray crossing a cell boundary at large coordinates (targetX rounds down in float to 1000.0f)
		Vector3f steepOrigin = new Vector3f(999.99994f, 500f, 1500f);
		Vector3f steepDir = new Vector3f(9e-8f, 0f, -1f).normalizeLocal();
		Ray steepRay = new Ray(steepOrigin, steepDir);
		steepRay.setLimit(1000.01f);
		CollisionResults steepResults = new CollisionResults(CollisionIntention.PHYSICAL.getId(), 1);
		assertTrue(terrain.collide(steepRay, steepOrigin.x + steepDir.x * steepRay.getLimit(), steepOrigin.y, steepResults));
		assertNotNull(steepResults.getClosestCollision());
		assertEquals(500f, steepResults.getClosestCollision().getContactPoint().z, 1e-2f);
	}

	@Test
	void collideAtOriginRejectsNaNAndHandlesDiagonalWhenNotOnlyFirst() {
		short[] raw = new short[8 * 8];
		Arrays.fill(raw, (short) 3200); // z = 100.0
		// Make cell (2,2) have flat p1 triangle (z1=z2=z3=100) and steep p4 triangle (z4=200)
		raw[3 * 8 + 3] = 6400; // (3,3) -> z = 200.0
		Terrain terrain = new Terrain();
		terrain.setHeightmap(raw, 8, 8);

		// NaN origin.z or NaN limit must not report a hit
		Ray nanOrigin = new Ray(new Vector3f(5f, 5f, Float.NaN), DOWN);
		nanOrigin.setLimit(50f);
		assertFalse(terrain.collideAtOrigin(nanOrigin, new CollisionResults(CollisionIntention.PHYSICAL.getId(), 1)));

		Ray nanLimit = new Ray(new Vector3f(5f, 5f, 110f), DOWN);
		nanLimit.setLimit(Float.NaN);
		assertFalse(terrain.collideAtOrigin(nanLimit, new CollisionResults(CollisionIntention.PHYSICAL.getId(), 1)));

		// On diagonal of cell (2,2): x=5, y=5 -> u=0.5, v=0.5, sum=1.0
		Ray diagRay = new Ray(new Vector3f(5f, 5f, 110f), DOWN);
		diagRay.setLimit(50f);
		CollisionResults allResults = new CollisionResults(CollisionIntention.PHYSICAL.getId(), 1, false, null);
		allResults.setInvalidateSlopingSurface(true);
		assertTrue(terrain.collideAtOrigin(diagRay, allResults));
		assertEquals(2, allResults.size());
	}

	@Test
	void cutoutAffectsOnlyOwnCellAndPreservesNeighborHeights() {
		int size = 16;
		short[] raw = new short[size * size];
		Arrays.fill(raw, (short) 3200); // z = 100.0
		// 2x2 cutout at cells (5..6, 5..6) -> world [10..14) x [10..14), with distinct vertex heights preserved
		raw[5 * size + 5] = (short) (3328 | TerrainHeightmap.CUTOUT_BIT); // z = 104.0
		raw[5 * size + 6] = (short) (3200 | TerrainHeightmap.CUTOUT_BIT);
		raw[6 * size + 5] = (short) (3200 | TerrainHeightmap.CUTOUT_BIT);
		raw[6 * size + 6] = (short) (3200 | TerrainHeightmap.CUTOUT_BIT);
		Terrain terrain = new Terrain();
		terrain.setHeightmap(raw, size, size);

		// Both triangles of every cutout cell (including SE triangle of (6,6)) must have no terrain
		for (int cx = 5; cx <= 6; cx++) {
			for (int cy = 5; cy <= 6; cy++) {
				for (float[] uv : new float[][] { { 0.4f, 0.4f }, { 1.6f, 1.6f } }) {
					float x = cx * 2f + uv[0], y = cy * 2f + uv[1];
					assertTrue(Float.isNaN(terrain.getZ(x, y)), "Expected cutout at (" + x + "," + y + ")");
					Ray r = new Ray(new Vector3f(x, y, 200f), DOWN);
					r.setLimit(200f);
					assertFalse(terrain.collideAtOrigin(r, new CollisionResults(CollisionIntention.PHYSICAL.getId(), 1)));
				}
			}
		}

		// Adjacent solid cells north/west of the cutout must remain solid and use the preserved vertex height at (5,5)=104
		assertEquals(103f, terrain.getZ(10.5f, 9.5f), 1e-3f); // cell (5,4), fx=0.25, fy=0.75 -> 100 + 0.75*(104-100)
		assertEquals(102f, terrain.getZ(9.5f, 9.5f), 1e-3f); // cell (4,4), upper tri uses p4=(5,5)=104 -> 100 + 0.5*(104-100)
		assertEquals(100f, terrain.getZ(9.5f, 12.5f), 1e-3f); // cell (4,6)
		assertEquals(100f, terrain.getZ(12.5f, 9.5f), 1e-3f); // cell (6,4)
	}

	private static short[] buildMixedHeightmap(int xSize, int ySize) {
		short[] raw = new short[xSize * ySize];
		Random rng = new Random(7);
		for (int x = 0; x < xSize; x++) {
			for (int y = 0; y < ySize; y++) {
				int tx = x / 8;
				int ty = y / 8;
				int mode = (tx * 3 + ty) % 5;
				int h = switch (mode) {
					case 0 -> 10000; // flat tile
					case 1 -> 10000 | TerrainHeightmap.CUTOUT_BIT; // all-cutout flat tile
					case 2 -> (20000 + rng.nextInt(200)) & ~1; // u8 delta tile (no cutouts)
					case 3 -> ((30000 + rng.nextInt(250)) & ~1) | (rng.nextInt(5) == 0 ? TerrainHeightmap.CUTOUT_BIT : 0); // u8 delta tile with cutouts
					default -> (rng.nextInt(65534) & ~1) | (rng.nextInt(15) == 0 ? TerrainHeightmap.CUTOUT_BIT : 0); // u16 tile with steep slopes and cutouts
				};
				raw[x * ySize + y] = (short) h;
			}
		}
		return raw;
	}

	private static boolean referenceIsCutoutOrOutOfBounds(short[] raw, int xSize, int ySize, int xIndex, int yIndex) {
		if (xIndex < 0 || yIndex < 0 || xIndex >= xSize || yIndex >= ySize)
			return true;
		if (xIndex == 0 || yIndex == 0)
			return false;
		return (raw[yIndex + xIndex * ySize] & TerrainHeightmap.CUTOUT_BIT) != 0;
	}

	private static float referenceGetZ(short[] raw, int xSize, int ySize, int xIndex, int yIndex) {
		if (xIndex < 0 || yIndex < 0 || xIndex > xSize || yIndex > ySize)
			return Float.NaN;
		if (xIndex == 0 || yIndex == 0 || xIndex == xSize || yIndex == ySize)
			return 0f;
		return (Short.toUnsignedInt(raw[yIndex + xIndex * ySize]) & ~TerrainHeightmap.CUTOUT_BIT) * Z_SCALE;
	}

	private static int referenceGetMaterialAt(byte[] materials, int xSize, int ySize, float x, float y) {
		int xIndex = (int) Math.floor(x / 2f);
		int yIndex = (int) Math.floor(y / 2f);
		if (xIndex < 0 || yIndex < 0 || xIndex >= xSize || yIndex >= ySize)
			return 0;
		return Byte.toUnsignedInt(materials[yIndex + xIndex * ySize]);
	}

	private static boolean referenceCollide(short[] raw, int xSize, int ySize, Ray ray, float targetX, float targetY, CollisionResults results) {
		float startX = ray.origin.x;
		float startY = ray.origin.y;
		float dx = targetX - startX;
		float dy = targetY - startY;
		int cellX = (int) Math.floor(startX / 2f);
		int cellY = (int) Math.floor(startY / 2f);
		int endCellX = (int) Math.floor(targetX / 2f);
		int endCellY = (int) Math.floor(targetY / 2f);
		int stepX = dx > 0 ? 1 : (dx < 0 ? -1 : 0);
		int stepY = dy > 0 ? 1 : (dy < 0 ? -1 : 0);
		float tDeltaX = stepX != 0 ? Math.abs(2f / dx) : Float.POSITIVE_INFINITY;
		float tDeltaY = stepY != 0 ? Math.abs(2f / dy) : Float.POSITIVE_INFINITY;
		float tMaxX = stepX != 0 ? ((cellX + (stepX > 0 ? 1 : 0)) * 2f - startX) / dx : Float.POSITIVE_INFINITY;
		float tMaxY = stepY != 0 ? ((cellY + (stepY > 0 ? 1 : 0)) * 2f - startY) / dy : Float.POSITIVE_INFINITY;
		boolean onlyFirst = results == null || results.isOnlyFirst();
		boolean collided = false;
		while (true) {
			if (referenceCollideCell(raw, xSize, ySize, cellX, cellY, ray, results)) {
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
		return collided;
	}

	private static boolean referenceCollideCell(short[] raw, int xSize, int ySize, int xNorthIdx, int yWestIdx, Ray ray, CollisionResults results) {
		if (referenceIsCutoutOrOutOfBounds(raw, xSize, ySize, xNorthIdx, yWestIdx))
			return false;
		float z1 = referenceGetZ(raw, xSize, ySize, xNorthIdx, yWestIdx);
		float z2 = referenceGetZ(raw, xSize, ySize, xNorthIdx, yWestIdx + 1);
		float z3 = referenceGetZ(raw, xSize, ySize, xNorthIdx + 1, yWestIdx);
		float z4 = referenceGetZ(raw, xSize, ySize, xNorthIdx + 1, yWestIdx + 1);
		int xNorth = xNorthIdx * 2;
		int yWest = yWestIdx * 2;
		Vector3f p2 = new Vector3f(xNorth, yWest + 2, z2);
		Vector3f p3 = new Vector3f(xNorth + 2, yWest, z3);
		boolean collided = referenceCollideTriangle(new Vector3f(xNorth, yWest, z1), p2, p3, ray, results);
		if (!collided || results != null && !results.isOnlyFirst())
			collided |= referenceCollideTriangle(new Vector3f(xNorth + 2, yWest + 2, z4), p2, p3, ray, results);
		return collided;
	}

	private static boolean referenceCollideTriangle(Vector3f p1, Vector3f p2, Vector3f p3, Ray ray, CollisionResults results) {
		Vector3f contact = new Vector3f();
		if (!ray.intersectWhere(p1, p2, p3, contact))
			return false;
		float distance = contact.distance(ray.origin);
		if (distance > ray.getLimit())
			return false;
		if (results != null) {
			float dz1 = p2.z - p1.z;
			float dz2 = p3.z - p1.z;
			if (results.shouldInvalidateSlopingSurface() && dz1 * dz1 + dz2 * dz2 > 4f)
				contact.setZ(Float.NaN);
			results.addCollision(new CollisionResult(contact, distance));
		}
		return true;
	}
}
