package com.aionemu.gameserver.geoEngine.models;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.geoEngine.collision.CollisionIntention;
import com.aionemu.gameserver.geoEngine.math.Matrix3f;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.geoEngine.models.GeoMap.Body;
import com.aionemu.gameserver.geoEngine.scene.Geometry;
import com.aionemu.gameserver.geoEngine.scene.Mesh;

class LineOfSightTest {

	private static final Body PLAYER = new Body(5, 20, 0, 2);

	@Test
	void lowCoverDoesNotHideHeads() {
		assertSight(true, map(wall(10, 0, 40, 0, 1.9f)), PLAYER, new Body(15, 20, 0, 2));
	}

	@Test
	void coverAboveHeadsHidesBodies() {
		assertSight(false, map(wall(10, 0, 40, 0, 2.1f)), PLAYER, new Body(15, 20, 0, 2));
	}

	@Test
	void gapAtTheBottomRevealsBodies() {
		assertSight(true, map(wall(10, 0, 40, 1.2f, 10)), PLAYER, new Body(15, 20, 0, 2));
	}

	@Test
	void tallBodyIsVisibleAboveCover() {
		assertSight(true, map(wall(10, 0, 40, 0, 2.5f)), PLAYER, new Body(15, 20, 0, 4));
	}

	@Test
	void narrowCoverHidesTheBody() {
		assertSight(false, map(wall(10, 19.6f, 20.4f, 0, 10)), PLAYER, new Body(15, 20, 0, 4));
	}

	private static void assertSight(boolean expected, GeoMap map, Body a, Body b) {
		assertEquals(expected, map.canSee(a, b, 1, null));
		assertEquals(expected, map.canSee(b, a, 1, null));
	}

	private static GeoMap map(Geometry geometry) {
		GeoMap map = new GeoMap(1);
		map.attachChild(geometry);
		map.updateModelBound();
		return map;
	}

	private static Geometry wall(float x, float minY, float maxY, float minZ, float maxZ) {
		return quad(x, minY, minZ, x, maxY, minZ, x, maxY, maxZ, x, minY, maxZ);
	}

	private static Geometry quad(float... coordinates) {
		FloatBuffer vertices = ByteBuffer.allocateDirect(coordinates.length * Float.BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer();
		vertices.put(coordinates).flip();
		ByteBuffer indices = ByteBuffer.allocateDirect(6 * Short.BYTES).order(ByteOrder.nativeOrder());
		for (int index : new int[] { 0, 1, 2, 0, 2, 3 })
			indices.putShort((short) index);
		indices.flip();
		Mesh mesh = new Mesh();
		mesh.setVertices(vertices);
		mesh.setIndices(indices.asShortBuffer());
		mesh.setCollisionIntentions(CollisionIntention.PHYSICAL.getId());
		mesh.createCollisionData();
		Geometry geometry = new Geometry("wall", mesh);
		geometry.setTransform(new Matrix3f(), Vector3f.ZERO, Vector3f.UNIT_XYZ);
		geometry.updateModelBound();
		return geometry;
	}
}
