package com.aionemu.gameserver.geoEngine.models;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Random;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.geoEngine.bounding.BoundingBox;
import com.aionemu.gameserver.geoEngine.collision.CollisionIntention;
import com.aionemu.gameserver.geoEngine.collision.CollisionResult;
import com.aionemu.gameserver.geoEngine.collision.CollisionResults;
import com.aionemu.gameserver.geoEngine.collision.IgnoreProperties;
import com.aionemu.gameserver.geoEngine.math.Matrix3f;
import com.aionemu.gameserver.geoEngine.math.Ray;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.geoEngine.scene.DoorNode;
import com.aionemu.gameserver.geoEngine.scene.Geometry;
import com.aionemu.gameserver.geoEngine.scene.Mesh;
import com.aionemu.gameserver.geoEngine.scene.Node;
import com.aionemu.gameserver.model.Race;

class GeoCollisionTest {

	@Test
	void boundingBoxIntersectsRespectsRayLimitAndInteriorRays() {
		BoundingBox box = new BoundingBox(new Vector3f(10f, 10f, 10f), 2f, 2f, 2f); // [8..12]^3

		Ray shortRay = new Ray(new Vector3f(0f, 10f, 10f), new Vector3f(1f, 0f, 0f));
		shortRay.setLimit(7.9f);
		assertFalse(box.intersects(shortRay));

		shortRay.setLimit(8f);
		long clip = box.clipRay(shortRay);
		assertTrue(clip >= 0L);
		assertEquals(8f, Float.intBitsToFloat((int) (clip >>> 32)), 1e-5f);
		assertEquals(8f, Float.intBitsToFloat((int) clip), 1e-5f);

		shortRay.setLimit(20f);
		clip = box.clipRay(shortRay);
		assertTrue(clip >= 0L);
		assertEquals(8f, Float.intBitsToFloat((int) (clip >>> 32)), 1e-5f);
		assertEquals(12f, Float.intBitsToFloat((int) clip), 1e-5f);

		// Ray completely inside the box
		Ray insideRay = new Ray(new Vector3f(9f, 10f, 10f), new Vector3f(1f, 0f, 0f));
		insideRay.setLimit(1f);
		clip = box.clipRay(insideRay);
		assertTrue(clip >= 0L);
		assertEquals(0f, Float.intBitsToFloat((int) (clip >>> 32)), 1e-5f);
		assertEquals(1f, Float.intBitsToFloat((int) clip), 1e-5f);

		// Negative and NaN limits must not intersect
		insideRay.setLimit(-1f);
		assertFalse(box.intersects(insideRay));
		insideRay.setLimit(Float.NaN);
		assertFalse(box.intersects(insideRay));
	}

	@Test
	void closestOnlyTightensLimitAcrossBihAndLeafMeshes() {
		GeoMap map = new GeoMap(1);
		Geometry farLeaf = createWall("far_leaf", 30f, 0f, 10f, 1);
		Geometry midBih = createWall("mid_bih", 20f, 0f, 10f, 16); // 32 triangles -> uses BIHTree
		Geometry nearBih = createWall("near_bih", 10f, 0f, 10f, 16);
		map.attachChild(farLeaf);
		map.attachChild(midBih);
		map.attachChild(nearBih);
		map.updateModelBound();

		assertEquals(3, map.getEntityCount());

		Ray ray = new Ray(new Vector3f(0f, 5.13f, 5.27f), new Vector3f(1f, 0f, 0f));
		ray.setLimit(50f);
		CollisionResults closest = CollisionResults.closest(CollisionIntention.PHYSICAL.getId(), 1);
		map.collideWith(ray, closest);

		assertEquals(1, closest.size());
		CollisionResult hit = closest.getClosestCollision();
		assertNotNull(hit);
		assertEquals(10f, hit.getDistance(), 1e-4f);
		assertEquals(10f, ray.getLimit(), 1e-4f);
		assertSame(nearBih, hit.getGeometry());

		// Full collection still returns all 3 walls in distance order
		Ray fullRay = new Ray(new Vector3f(0f, 5.13f, 5.27f), new Vector3f(1f, 0f, 0f));
		fullRay.setLimit(50f);
		CollisionResults all = new CollisionResults(CollisionIntention.PHYSICAL.getId(), 1);
		map.collideWith(fullRay, all);
		assertEquals(3, all.size());
		assertSame(nearBih, all.getCollision(0).getGeometry());
		assertSame(midBih, all.getCollision(1).getGeometry());
		assertSame(farLeaf, all.getCollision(2).getGeometry());
	}

	@Test
	void doorNodeRespectsActiveStateAndIgnoreStaticId() {
		GeoMap map = new GeoMap(1);
		DoorNode door = new DoorNode(42, false);
		door.setCollisionIntentions(CollisionIntention.DOOR.getId());
		door.attachChild(createWall("door_geom", 10f, 0f, 10f, 1, CollisionIntention.DOOR.getId()));
		door.updateModelBound();
		map.attachChild(door);
		map.updateModelBound();

		assertFalse(map.hasCollision(0f, 5f, 5f, 20f, 5f, 5f, 1, CollisionIntention.DOOR.getId(), null));

		map.setDoorState(1, 42, false);
		assertTrue(map.hasCollision(0f, 5f, 5f, 20f, 5f, 5f, 1, CollisionIntention.DOOR.getId(), null));
		assertFalse(map.hasCollision(0f, 5f, 5f, 20f, 5f, 5f, 1, CollisionIntention.DOOR.getId(), IgnoreProperties.of(42)));
		assertFalse(map.hasCollision(0f, 5f, 5f, 20f, 5f, 5f, 2, CollisionIntention.DOOR.getId(), null));
	}

	@Test
	void bihTreePlanePaddingRemainsEffectiveAtLargeLocalCoordinates() {
		// At 4096f, ulp(4096f) = 4.8828125e-4f > 0.0001f * 2, so a fixed 0.0001f epsilon rounds to zero
		Geometry largeWall = createWall("large_wall", 4096f, 4096f, 4106f, 16);
		Ray ray = new Ray(new Vector3f(4090f, 4101f, 4101f), new Vector3f(1f, 0f, 0f));
		ray.setLimit(20f);
		CollisionResults results = CollisionResults.closest(CollisionIntention.PHYSICAL.getId(), 1);

		assertTrue(largeWall.collideWith(ray, results) > 0);
		CollisionResult hit = results.getClosestCollision();
		assertNotNull(hit);
		assertEquals(6f, hit.getDistance(), 1e-4f);
	}

	@Test
	void bihTreeRejectsNonFiniteRayDirection() {
		Geometry wall = createWall("nan_wall", 10f, 0f, 10f, 16);
		Ray nanDir = new Ray(new Vector3f(0f, 5f, 5f), new Vector3f(Float.NaN, 0f, 0f));
		nanDir.setLimit(20f);
		CollisionResults results = CollisionResults.closest(CollisionIntention.PHYSICAL.getId(), 1);

		assertEquals(0, wall.collideWith(nanDir, results));
		assertEquals(0, wall.getMesh().collideWith(nanDir, wall, 0f, nanDir.getLimit(), results));
		assertEquals(0, results.size());
	}

	@Test
	void objectsCanBeAttachedAfterUpdateModelBound() {
		GeoMap map = new GeoMap(1);
		Geometry first = createWall("first", 10f, 0f, 10f, 1);
		Geometry second = createWall("second", 20f, 0f, 10f, 1);
		Geometry distant = createWall("distant", 300f, 0f, 10f, 1);

		map.attachChild(first);
		map.updateModelBound();
		map.indexMeshMaterials();
		assertEquals(1, map.getQuantity());
		assertEquals(1, map.getEntityCount());

		map.attachChild(second);
		map.attachChild(distant);
		map.updateModelBound();
		assertEquals(3, map.getQuantity());
		assertEquals(3, map.getEntityCount());
		assertTrue(map.hasCollision(0f, 5f, 5f, 15f, 5f, 5f, 1, CollisionIntention.PHYSICAL.getId(), null));
		assertTrue(map.hasCollision(15f, 5f, 5f, 25f, 5f, 5f, 1, CollisionIntention.PHYSICAL.getId(), null));
		assertTrue(map.hasCollision(295f, 5f, 5f, 305f, 5f, 5f, 1, CollisionIntention.PHYSICAL.getId(), null));
	}

	@Test
	void objectGridTightensLimitAndHandlesSubnormalRayDirection() {
		GeoMap map = new GeoMap(1);
		Geometry nearWall = createWall("near", 10f, 0f, 10f, 1);
		int[] farCalls = { 0 };
		Node farSpy = new Node("far_spy") {
			@Override
			protected boolean canCollide(CollisionResults results) {
				farCalls[0]++;
				return super.canCollide(results);
			}
		};
		farSpy.attachChild(createWall("far", 30f, 0f, 10f, 1));
		farSpy.updateModelBound();
		BoundingBox farBound = (BoundingBox) farSpy.getWorldBound();
		float minY = farBound.getCenterY() - farBound.getYExtent();

		map.attachChild(nearWall);
		map.attachChild(farSpy);
		map.updateModelBound();
		map.indexMeshMaterials();

		// Closest-only hit on nearWall (distance 10) must tighten the limit and skip farSpy (x=30)
		Ray ray = new Ray(new Vector3f(0f, 5f, 5f), new Vector3f(1f, 0f, 0f));
		ray.setLimit(50f);
		CollisionResults closest = CollisionResults.closest(CollisionIntention.PHYSICAL.getId(), 1);
		assertEquals(1, map.collideWith(ray, closest));
		assertEquals(10f, closest.getClosestCollision().getDistance(), 1e-4f);
		assertEquals(0, farCalls[0]);

		// Ray starting right on farSpy's AABB minY face with subnormal dy must not be falsely culled by 0 * Infinity = NaN
		Ray subnormalRay = new Ray(new Vector3f(20f, minY, 5f), new Vector3f(1f, Float.MIN_VALUE, 0f));
		subnormalRay.setLimit(20f);
		map.collideWith(subnormalRay, CollisionResults.closest(CollisionIntention.PHYSICAL.getId(), 1));
		assertEquals(1, farCalls[0]);
	}

	@Test
	void objectGridFindsTheSameCollisionsAsCheckingEachObject() {
		Random random = new Random(1);
		Geometry[] walls = new Geometry[200];
		GeoMap map = new GeoMap(1);
		for (int i = 0; i < walls.length; i++) {
			walls[i] = createWall("wall" + i, 0f, 0f, 1f, 1);
			double angle = random.nextDouble() * Math.PI * 2;
			float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
			// some walls are longer than multiple grid cells, some are on negative coordinates
			Vector3f scale = new Vector3f(1f, i % 10 == 0 ? 200f : 1f + random.nextFloat() * 30f, 5f + random.nextFloat() * 20f);
			Vector3f location = new Vector3f(random.nextFloat() * 400f - 50f, random.nextFloat() * 300f - 50f, random.nextFloat() * 10f);
			walls[i].setTransform(new Matrix3f(cos, -sin, 0f, sin, cos, 0f, 0f, 0f, 1f), location, scale);
			map.attachChild(walls[i]);
		}
		map.updateModelBound();

		byte intentions = CollisionIntention.PHYSICAL.getId();
		int raysWithCollisions = 0;
		for (int i = 0; i < 20000; i++) {
			// whole numbers also produce rays along and exactly on cell borders
			Vector3f origin = new Vector3f(random.nextInt(600) - 150f, random.nextInt(500) - 150f, random.nextInt(30));
			Vector3f target = switch (i % 4) {
				case 0 -> new Vector3f(origin.x, random.nextInt(500) - 150f, origin.z);
				case 1 -> new Vector3f(random.nextInt(600) - 150f, origin.y, origin.z);
				default -> new Vector3f(random.nextInt(600) - 150f, random.nextInt(500) - 150f, random.nextInt(30));
			};
			float distance = origin.distance(target);
			if (distance == 0f)
				continue;
			Vector3f direction = target.subtract(origin).divideLocal(distance);
			float limit = i % 5 == 0 ? Float.POSITIVE_INFINITY : distance;
			CollisionResults expected = new CollisionResults(intentions, 1);
			for (Geometry wall : walls)
				wall.collideWith(createRay(origin, direction, limit), expected);
			CollisionResults all = new CollisionResults(intentions, 1);
			CollisionResults closest = CollisionResults.closest(intentions, 1);
			CollisionResults first = new CollisionResults(intentions, 1, true);
			assertEquals(expected.size(), map.collideWith(createRay(origin, direction, limit), all), "from " + origin + " to " + target);
			map.collideWith(createRay(origin, direction, limit), closest);
			map.collideWith(createRay(origin, direction, limit), first);
			assertEquals(expected.size() > 0, closest.size() > 0);
			assertEquals(expected.size() > 0, first.size() > 0);
			for (int j = 0; j < expected.size(); j++)
				assertEquals(expected.getCollision(j).getDistance(), all.getCollision(j).getDistance());
			if (expected.size() > 0) {
				raysWithCollisions++;
				assertEquals(expected.getClosestCollision().getDistance(), closest.getClosestCollision().getDistance());
			}
		}
		assertTrue(raysWithCollisions > 5000);
	}

	@Test
	void ignorePropertiesReusesCachedSingletonsForNonPositiveStaticId() {
		assertSame(IgnoreProperties.ELYOS, IgnoreProperties.of(Race.ELYOS, 0));
		assertSame(IgnoreProperties.ASMODIANS, IgnoreProperties.of(Race.ASMODIANS, 0));
		assertSame(IgnoreProperties.BALAUR, IgnoreProperties.of(Race.DRAKAN, 0));
		assertNotSame(IgnoreProperties.ELYOS, IgnoreProperties.of(Race.ELYOS, 123));
	}

	@Test
	void boundingBoxCollideWithRayReportsOnlyActualSurfaceCrossings() {
		BoundingBox box = new BoundingBox(new Vector3f(10f, 10f, 10f), 2f, 2f, 2f); // [8..12]^3

		// Passes completely through: 2 hits at 8 and 12
		Ray through = new Ray(new Vector3f(0f, 10f, 10f), new Vector3f(1f, 0f, 0f));
		through.setLimit(20f);
		CollisionResults res = new CollisionResults(CollisionIntention.PHYSICAL.getId(), 1);
		assertEquals(2, box.collideWith(through, res));
		assertEquals(8f, res.getCollision(0).getDistance(), 1e-5f);
		assertEquals(12f, res.getCollision(1).getDistance(), 1e-5f);

		// Enters from outside and ends inside: 1 hit at 8 (no fake hit at limit=10)
		Ray endsInside = new Ray(new Vector3f(0f, 10f, 10f), new Vector3f(1f, 0f, 0f));
		endsInside.setLimit(10f);
		res.clear();
		assertEquals(1, box.collideWith(endsInside, res));
		assertEquals(8f, res.getCollision(0).getDistance(), 1e-5f);

		// Starts inside and exits: 1 hit at 3 (no fake hit at origin=0)
		Ray startsInside = new Ray(new Vector3f(9f, 10f, 10f), new Vector3f(1f, 0f, 0f));
		startsInside.setLimit(10f);
		res.clear();
		assertEquals(1, box.collideWith(startsInside, res));
		assertEquals(3f, res.getCollision(0).getDistance(), 1e-5f);

		// Completely inside: 0 hits
		Ray staysInside = new Ray(new Vector3f(9f, 10f, 10f), new Vector3f(1f, 0f, 0f));
		staysInside.setLimit(1f);
		res.clear();
		assertEquals(0, box.collideWith(staysInside, res));
	}

	@Test
	void nodeClonePreservesChildGeometryTransforms() throws CloneNotSupportedException {
		Node node = new Node("parent");
		Geometry wall = createWall("wall", 10f, 0f, 10f, 1);
		wall.setTransform(new Matrix3f(), new Vector3f(25f, 0f, 0f), Vector3f.UNIT_XYZ);
		node.attachChild(wall);
		node.updateModelBound();

		Node clone = node.clone();
		clone.updateModelBound();
		Ray ray = new Ray(new Vector3f(0f, 5f, 5f), new Vector3f(1f, 0f, 0f));
		ray.setLimit(50f);
		CollisionResults res = CollisionResults.closest(CollisionIntention.PHYSICAL.getId(), 1);
		assertEquals(1, clone.collideWith(ray, res));
		assertEquals(35f, res.getClosestCollision().getDistance(), 1e-4f);
	}

	private static Ray createRay(Vector3f origin, Vector3f direction, float limit) {
		Ray ray = new Ray(origin, direction);
		ray.setLimit(limit);
		return ray;
	}

	private static Geometry createWall(String name, float x, float minYZ, float maxYZ, int gridCells) {
		return createWall(name, x, minYZ, maxYZ, gridCells, CollisionIntention.PHYSICAL.getId());
	}

	private static Geometry createWall(String name, float x, float minYZ, float maxYZ, int gridCells, byte intentions) {
		int vertsPerSide = gridCells + 1;
		FloatBuffer vertices = ByteBuffer.allocateDirect(vertsPerSide * vertsPerSide * 3 * Float.BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer();
		float step = (maxYZ - minYZ) / gridCells;
		for (int iy = 0; iy <= gridCells; iy++) {
			for (int iz = 0; iz <= gridCells; iz++)
				vertices.put(x).put(minYZ + iy * step).put(minYZ + iz * step);
		}
		vertices.flip();

		int triCount = gridCells * gridCells * 2;
		ByteBuffer indices = ByteBuffer.allocateDirect(triCount * 3 * Short.BYTES).order(ByteOrder.nativeOrder());
		for (int iy = 0; iy < gridCells; iy++) {
			for (int iz = 0; iz < gridCells; iz++) {
				short v00 = (short) (iy * vertsPerSide + iz);
				short v10 = (short) ((iy + 1) * vertsPerSide + iz);
				short v11 = (short) ((iy + 1) * vertsPerSide + iz + 1);
				short v01 = (short) (iy * vertsPerSide + iz + 1);
				indices.putShort(v00).putShort(v10).putShort(v11);
				indices.putShort(v00).putShort(v11).putShort(v01);
			}
		}
		indices.flip();

		Mesh mesh = new Mesh();
		mesh.setVertices(vertices);
		mesh.setIndices(indices.asShortBuffer());
		mesh.setCollisionIntentions(intentions);
		mesh.createCollisionData();
		Geometry geometry = new Geometry(name, mesh);
		geometry.setTransform(new Matrix3f(), Vector3f.ZERO, Vector3f.UNIT_XYZ);
		geometry.updateModelBound();
		return geometry;
	}
}
