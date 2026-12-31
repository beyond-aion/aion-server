package com.aionemu.gameserver.world;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.world.zone.ZoneInstance;

class WorldPositionTest {

	private static final int ROUNDS = 20_000;

	private final TestMap map = new TestMap();

	@Test
	void ignoresStepFromOutdatedPosition() {
		WorldPosition position = position(10);
		int version = position.getVersion();
		position.setXYZH(20f, 0f, 0f, (byte) 0);
		assertFalse(position.setXYZH(11, 0, 0, (byte) 0, version));
		assertEquals(20, position.getX());
	}

	@Test
	void ignoresStepAfterStoppingOnTheSameSpot() {
		WorldPosition position = position(10);
		int version = position.getVersion();
		position.setXYZH(10f, 0f, 0f, (byte) 0);
		assertFalse(position.setXYZH(11, 0, 0, (byte) 0, version));
		assertEquals(10, position.getX());
	}

	@Test
	void takesStepFromCurrentPosition() {
		WorldPosition position = position(10);
		assertTrue(position.setXYZH(11, 0, 0, (byte) 3, position.getVersion()));
		assertEquals(11, position.getX());
		assertEquals(3, position.getHeading());
	}

	@Test
	void ignoresStepAndRegionAfterDespawn() {
		WorldPosition position = position(10);
		TestObject object = spawn(position);
		int version = position.getVersion();
		assertSame(map.left, position.leaveMapRegion(object));
		assertFalse(position.setXYZH(60, 0, 0, (byte) 0, version));
		assertNull(position.updateMapRegion(object));
		assertTrue(map.left.getObjects().isEmpty());
		assertTrue(map.right.getObjects().isEmpty());
	}

	@Test
	void doesNotReturnToRegionOfLeftPosition() {
		WorldPosition oldPosition = position(10);
		TestObject object = spawn(oldPosition);
		oldPosition.setXYZH(60f, 0f, 0f, (byte) 0); // the region change is still to come when the object is teleported
		oldPosition.leaveMapRegion(object);
		object.setPosition(position(20));
		object.setIsSpawned(true);
		map.left.add(object);
		assertNull(oldPosition.updateMapRegion(object));
		assertTrue(map.left.getObjects().contains(object));
		assertTrue(map.right.getObjects().isEmpty());
	}

	@Test
	void entersRegionOfNewestPosition() {
		WorldPosition position = position(10);
		TestObject object = spawn(position);
		position.setXYZH(60f, 0f, 0f, (byte) 0);
		position.setXYZH(20f, 0f, 0f, (byte) 0); // another thread moves it back before the region changes
		assertSame(map.left, position.updateMapRegion(object));
		assertTrue(map.right.getObjects().isEmpty());
		position.setXYZH(60f, 0f, 0f, (byte) 0);
		assertSame(map.right, position.updateMapRegion(object));
		assertTrue(map.left.getObjects().isEmpty());
	}

	@Test
	void staysInOneRegionWhenMovedByTwoThreads() throws Exception {
		WorldPosition position = position(10);
		TestObject object = spawn(position);
		race(() -> move(object, position, 60), () -> move(object, position, 10), () -> {
			MapRegion expected = map.getRegion(position.getX(), 0, 0);
			assertSame(expected, position.getMapRegion());
			assertTrue(expected.getObjects().contains(object));
			assertEquals(1, map.left.getObjects().size() + map.right.getObjects().size());
		});
	}

	@Test
	void isInNoRegionWhenDespawnedWhileMoving() throws Exception {
		AtomicReference<TestObject> object = new AtomicReference<>(spawn(position(10)));
		race(() -> move(object.get(), object.get().getPosition(), 60), () -> object.get().getPosition().leaveMapRegion(object.get()), () -> {
			assertEquals(0, map.left.getObjects().size() + map.right.getObjects().size());
			object.set(spawn(position(10)));
		});
	}

	private static void move(TestObject object, WorldPosition position, float x) {
		position.setXYZH(x, 0f, 0f, (byte) 0);
		position.updateMapRegion(object);
	}

	private static void race(Runnable first, Runnable second, Runnable check) throws Exception {
		AtomicReference<Throwable> error = new AtomicReference<>();
		CyclicBarrier start = new CyclicBarrier(2), end = new CyclicBarrier(2, () -> {
			try {
				check.run();
			} catch (Throwable t) {
				error.compareAndSet(null, t);
			}
		});
		Thread[] threads = { thread(first, start, end, error), thread(second, start, end, error) };
		for (Thread thread : threads)
			thread.join(30_000);
		if (error.get() != null)
			fail(error.get());
		for (Thread thread : threads)
			assertFalse(thread.isAlive(), "Threads are stuck");
	}

	private static Thread thread(Runnable action, CyclicBarrier start, CyclicBarrier end, AtomicReference<Throwable> error) {
		return Thread.ofPlatform().daemon().start(() -> {
			try {
				for (int i = 0; i < ROUNDS; i++) {
					start.await(20, TimeUnit.SECONDS);
					action.run();
					end.await(20, TimeUnit.SECONDS);
				}
			} catch (Exception e) {
				error.compareAndSet(null, e);
			}
		});
	}

	private WorldPosition position(float x) {
		return new WorldPosition(1, x, 0, 0, (byte) 0, map.getRegion(x, 0, 0));
	}

	private static TestObject spawn(WorldPosition position) {
		TestObject object = new TestObject(position);
		object.setIsSpawned(true);
		position.getMapRegion().add(object);
		return object;
	}

	private static class TestObject extends VisibleObject {

		TestObject(WorldPosition position) {
			super(1, null, null, null, position);
		}
	}

	/** Two regions next to each other, the border is at x = 50. */
	private static class TestMap extends WorldMapInstance {

		private MapRegion left, right;

		TestMap() {
			super(null, 1, 0, _ -> null);
		}

		@Override
		protected void initMapRegions() {
			left = new MapRegion(0, this, new ZoneInstance[0]);
			right = new MapRegion(1, this, new ZoneInstance[0]);
		}

		@Override
		public MapRegion getRegion(float x, float y, float z) {
			return x < 50 ? left : right;
		}

		@Override
		public boolean isPersonal() {
			return false;
		}

		@Override
		public int getOwnerId() {
			return 0;
		}
	}
}
