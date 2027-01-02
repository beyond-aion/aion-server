package com.aionemu.gameserver.geoEngine.models;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.geoEngine.collision.CollisionIntention;
import com.aionemu.gameserver.geoEngine.math.Matrix3f;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.geoEngine.scene.Geometry;
import com.aionemu.gameserver.geoEngine.scene.Mesh;

/**
 * Pins which surface {@link GeoMap#getGroundZ(float, float, float, int)} picks when several lie above each other: the nearest one below the queried
 * height (or less than 0.1 m above it), and only if there is none, the nearest one above.
 */
class GeoMapGroundZTest {

	private static final float DELTA = 0.001f;

	private static GeoMap mapWithFloors(float... floorHeights) {
		GeoMap map = new GeoMap(1);
		for (float z : floorHeights)
			map.attachChild(floor(z));
		map.updateModelBound();
		return map;
	}

	/** A horizontal 10 x 10 m square at the given height, spanning x and y from 0 to 10. */
	private static Geometry floor(float z) {
		return slope(z, z);
	}

	/** Same as {@link #floor(float)}, but rising from startZ at x 0 to endZ at x 10. */
	private static Geometry slope(float startZ, float endZ) {
		Mesh mesh = new Mesh();
		mesh.setVertices(FloatBuffer.wrap(new float[] { 0, 0, startZ, 10, 0, endZ, 0, 10, startZ, 10, 10, endZ }));
		mesh.setIndices(ShortBuffer.wrap(new short[] { 0, 1, 2, 1, 3, 2 }));
		mesh.setCollisionIntentions(CollisionIntention.PHYSICAL.getId());
		Geometry geometry = new Geometry("floor", mesh);
		geometry.setTransform(new Matrix3f(), new Vector3f(), new Vector3f(1, 1, 1));
		geometry.updateModelBound();
		return geometry;
	}

	/** Flat terrain at the given height, covering x and y from 0 to 14 (the outermost points of a terrain are always at height 0). */
	private static Terrain flatTerrain(float z) {
		short[] heightmap = new short[64];
		Arrays.fill(heightmap, (short) (z * 32));
		Terrain terrain = new Terrain();
		terrain.setHeightmap(heightmap, 8, 8);
		return terrain;
	}

	@Test
	void testSurfaceBelowWinsOverSurfaceAbove() {
		GeoMap map = mapWithFloors(10, 11.5f);
		assertEquals(10, map.getGroundZ(5, 5, 10.05f, 1), DELTA); // standing under a bridge
		assertEquals(10, map.getGroundZ(5, 5, 11.2f, 1), DELTA); // the bridge is 0.3 m above, too high to stand on
		assertEquals(11.5f, map.getGroundZ(5, 5, 11.55f, 1), DELTA); // standing on the bridge
		assertEquals(11.5f, map.getGroundZ(5, 5, 20, 1), DELTA); // falling from far above
	}

	@Test
	void testSurfaceSlightlyAboveCountsAsGround() {
		GeoMap map = mapWithFloors(10, 11.5f);
		assertEquals(11.5f, map.getGroundZ(5, 5, 11.45f, 1), DELTA); // 5 cm below the bridge, nearer than the ground 1.45 m down
	}

	@Test
	void testNearestSurfaceWinsWithinTolerance() {
		GeoMap map = mapWithFloors(10, 10.08f);
		assertEquals(10, map.getGroundZ(5, 5, 10.03f, 1), DELTA); // 3 cm above the lower one, 5 cm below the upper one
		assertEquals(10.08f, map.getGroundZ(5, 5, 10.06f, 1), DELTA); // 6 cm above the lower one, 2 cm below the upper one
	}

	@Test
	void testSteepSurfaceIsIgnored() {
		GeoMap map = mapWithFloors(10);
		map.attachChild(slope(10, 21)); // 47.7°
		map.updateModelBound();
		assertEquals(15.5f, map.getGroundZ(5, 5, 16, 1), DELTA);
		assertEquals(10, map.getGroundZ(5, 5, 16, 1, true), DELTA);
	}

	@Test
	void testWalkableSlopeIsNotIgnored() {
		GeoMap map = mapWithFloors(10);
		map.attachChild(slope(10, 19)); // 42°
		map.updateModelBound();
		assertEquals(14.5f, map.getGroundZ(5, 5, 16, 1, true), DELTA);
	}

	@Test
	void testSteepTerrainIsIgnored() {
		short[] heightmap = new short[64]; // rises by 2.5 m per 2 m along the first axis
		for (int i = 0; i < heightmap.length; i++)
			heightmap[i] = (short) (i / 8 * 80);
		Terrain terrain = new Terrain();
		terrain.setHeightmap(heightmap, 8, 8);
		GeoMap map = new GeoMap(1);
		map.setTerrain(terrain);
		assertEquals(6.25f, map.getGroundZ(5, 5, 20, 1), DELTA);
		assertEquals(Float.NaN, map.getGroundZ(5, 5, 20, 1, true));
	}

	@Test
	void testSurfaceAboveIsUsedIfNothingIsBelow() {
		GeoMap map = mapWithFloors(10, 11.5f);
		assertEquals(10, map.getGroundZ(5, 5, 9, 1), DELTA); // below everything: the lowest surface is the nearest above
		assertEquals(10, map.getGroundZ(5, 5, -500, 1), DELTA);
	}

	@Test
	void testNoSurface() {
		GeoMap map = mapWithFloors(10);
		assertEquals(Float.NaN, map.getGroundZ(50, 50, 10, 1));
	}

	@Test
	void testTerrainAndMeshesCompete() {
		GeoMap map = mapWithFloors(5, 11.5f); // a cave floor under the terrain and a bridge over it
		map.setTerrain(flatTerrain(10));
		assertEquals(10, map.getGroundZ(5, 5, 10.05f, 1), DELTA);
		assertEquals(10, map.getGroundZ(5, 5, 11, 1), DELTA);
		assertEquals(11.5f, map.getGroundZ(5, 5, 11.5f, 1), DELTA);
		assertEquals(5, map.getGroundZ(5, 5, 9.5f, 1), DELTA); // inside the cave
	}
}
