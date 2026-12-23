package com.aionemu.gameserver.geoEngine.models;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.geoEngine.collision.CollisionIntention;
import com.aionemu.gameserver.geoEngine.math.Matrix3f;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.geoEngine.scene.Geometry;
import com.aionemu.gameserver.geoEngine.scene.Mesh;

class PassByMaterialTest {

	private static GeoMap map;

	/**
	 * A 10x10 m wall in the plane x = 50 (y 0-10, z 0-10) with the flame gate material.
	 */
	@BeforeAll
	static void createMap() {
		FloatBuffer vertices = ByteBuffer.allocateDirect(4 * 3 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
		vertices.put(new float[] { 50, 0, 0, 50, 10, 0, 50, 10, 10, 50, 0, 10 }).flip();
		ByteBuffer indices = ByteBuffer.allocateDirect(6).order(ByteOrder.nativeOrder());
		indices.put(new byte[] { 0, 1, 2, 0, 2, 3 }).flip();
		Mesh mesh = new Mesh();
		mesh.setVertices(vertices);
		mesh.setIndices(indices);
		mesh.setMaterialId((byte) 16);
		mesh.setCollisionIntentions(CollisionIntention.MATERIAL.getId());
		mesh.createCollisionData();
		Geometry wall = new Geometry("wall", mesh);
		wall.setTransform(new Matrix3f(), Vector3f.ZERO, Vector3f.UNIT_XYZ);
		wall.updateModelBound();
		map = new GeoMap(1);
		map.attachChild(wall);
		map.updateModelBound();
		map.indexMeshMaterials();
	}

	@Test
	void crossingIsFoundInBothDirections() {
		assertTrue(map.hasPassByMaterials());
		assertEquals(16, map.findPassByMaterialGeometry(49.5f, 5, 5, 50.5f, 5, 5).getMaterialId());
		assertEquals(16, map.findPassByMaterialGeometry(50.5f, 5, 5, 49.5f, 5, 5).getMaterialId());
		assertNotNull(map.findPassByMaterialGeometry(40, 2, 1, 60, 8, 9), "a long step through the wall");
	}

	@Test
	void stepsNotThroughTheWallFindNothing() {
		assertNull(map.findPassByMaterialGeometry(48, 5, 5, 49.9f, 5, 5), "ends before the wall");
		assertNull(map.findPassByMaterialGeometry(50.1f, 5, 5, 52, 5, 5), "starts behind the wall");
		assertNull(map.findPassByMaterialGeometry(49.5f, 15, 5, 50.5f, 15, 5), "passes beside the wall");
		assertNull(map.findPassByMaterialGeometry(49, 2, 5, 49, 8, 5), "moves along the wall");
	}

	@Test
	void tinyStepsAreIgnored() {
		assertNull(map.findPassByMaterialGeometry(49.99f, 5, 5, 50.01f, 5, 5));
		assertNotNull(map.findPassByMaterialGeometry(49.98f, 5, 5, 50.02f, 5, 5));
	}

	@Test
	void passByMaterialsAreNoSurfaceMaterials() {
		assertTrue(GeoMap.isPassByMaterial(11));
		assertTrue(GeoMap.isPassByMaterial(16));
		assertFalse(GeoMap.isPassByMaterial(12));
		assertEquals(0, map.getMaterialAt(50, 5, 0, 1));
	}
}
