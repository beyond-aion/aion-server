package com.aionemu.gameserver.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.model.gameobjects.VisibleObject;

class PositionUtilTest {

	@Test
	void sortsByDistance() {
		VisibleObject center = new TestObject(1, 100), near = new TestObject(2, 99), middle = new TestObject(3, 105), far = new TestObject(4, 80);
		assertEquals(List.of(center, near, middle, far), PositionUtil.sortByDistance(List.of(far, middle, center, near), center));
	}

	@Test
	void sortsObjectsThatMoveMeanwhile() {
		Random random = new Random(1);
		List<TestObject> objects = Stream.<TestObject>generate(() -> new TestObject(random.nextInt(), 0) {

			@Override
			public float getX() {
				return random.nextFloat();
			}
		}).limit(1000).toList();
		assertEquals(new HashSet<>(objects), new HashSet<>(PositionUtil.sortByDistance(objects, new TestObject(1, 0))));
	}

	private static class TestObject extends VisibleObject {

		private final float x;

		TestObject(int objectId, float x) {
			super(objectId, null, null, null, null);
			this.x = x;
		}

		@Override
		public float getX() {
			return x;
		}

		@Override
		public float getY() {
			return 0;
		}

		@Override
		public float getZ() {
			return 0;
		}

		@Override
		public String getName() {
			return "test";
		}
	}
}
