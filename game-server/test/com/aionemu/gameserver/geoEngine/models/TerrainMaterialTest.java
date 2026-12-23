package com.aionemu.gameserver.geoEngine.models;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.Random;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.geoEngine.collision.CollisionIntention;
import com.aionemu.gameserver.geoEngine.collision.CollisionResults;
import com.aionemu.gameserver.geoEngine.math.Ray;
import com.aionemu.gameserver.geoEngine.math.Vector3f;

class TerrainMaterialTest {

	private static final int SIZE = 9;

	private static Terrain createTerrain(long seed, int materialId) {
		Random random = new Random(seed);
		short[] heightmap = new short[SIZE * SIZE];
		for (int i = 0; i < heightmap.length; i++)
			heightmap[i] = (short) ((3200 + random.nextInt(320)) & ~TerrainHeightmap.CUTOUT_BIT); // z 100-110
		Terrain terrain = new Terrain();
		terrain.setHeightmap(heightmap, SIZE, SIZE);
		byte[] materials = new byte[SIZE * SIZE];
		Arrays.fill(materials, (byte) materialId);
		terrain.setMaterials(materials, SIZE, SIZE);
		return terrain;
	}

	@Test
	void terrainZMatchesRenderedFaces() {
		Terrain terrain = createTerrain(1, 0);
		Random random = new Random(2);
		for (int i = 0; i < 1000; i++) {
			float x = 2 + random.nextFloat() * 12, y = 2 + random.nextFloat() * 12;
			CollisionResults results = new CollisionResults(CollisionIntention.PHYSICAL.getId(), 1);
			Ray ray = new Ray(new Vector3f(x, y, 500), new Vector3f(0, 0, -1));
			ray.setLimit(1000);
			assertTrue(terrain.collideAtOrigin(ray, results));
			assertEquals(results.getClosestCollision().getContactPoint().getZ(), terrain.getZ(x, y), 0.001f, "x=" + x + " y=" + y);
		}
	}

	@Test
	void terrainCutoutHasNoZ() {
		short[] heightmap = new short[SIZE * SIZE];
		Arrays.fill(heightmap, (short) 3200);
		heightmap[3 * SIZE + 3] = (short) (3200 | TerrainHeightmap.CUTOUT_BIT);
		Terrain terrain = new Terrain();
		terrain.setHeightmap(heightmap, SIZE, SIZE);
		assertTrue(Float.isNaN(terrain.getZ(6.2f, 6.2f)));
		assertTrue(Float.isNaN(terrain.getZ(7.8f, 7.8f)));
		assertEquals(100, terrain.getZ(5.8f, 6.2f), 0.001f);
		assertEquals(100, terrain.getZ(6.2f, 5.8f), 0.001f);
		assertEquals(100, terrain.getZ(10.5f, 10.5f), 0.001f);
	}

	@Test
	void terrainMaterialIsFoundWithinTolerance() {
		GeoMap map = new GeoMap(1);
		Terrain terrain = createTerrain(3, 12);
		map.setTerrain(terrain);
		float x = 7.3f, y = 8.1f, z = terrain.getZ(x, y);
		assertTrue(map.hasMaterial(materialId -> materialId == 12));
		assertEquals(12, map.getMaterialAt(x, y, z, 1));
		assertEquals(12, map.getMaterialAt(x, y, z + 1.9f, 1));
		assertEquals(0, map.getMaterialAt(x, y, z + 2.1f, 1));
		assertEquals(12, map.getMaterialAt(x, y, z - 1.9f, 1));
		assertEquals(12, map.getMaterialAt(x, y, z - 10, 1), "a position below the terrain without any surface below is lifted onto the terrain");
	}

	@Test
	void noBreathingMaterialIsFoundAtAnyDepth() {
		GeoMap map = new GeoMap(1);
		Terrain terrain = createTerrain(4, GeoMap.NO_BREATHING_MATERIAL_ID);
		map.setTerrain(terrain);
		float x = 9.9f, y = 4.4f, z = terrain.getZ(x, y);
		assertTrue(map.mayHaveMaterialAt(x, y, z - 50, materialId -> materialId == GeoMap.NO_BREATHING_MATERIAL_ID));
		assertEquals(GeoMap.NO_BREATHING_MATERIAL_ID, map.getMaterialAt(x, y, z - 50, 1));
		assertEquals(0, map.getMaterialAt(x, y, z + 3, 1));
	}
}
