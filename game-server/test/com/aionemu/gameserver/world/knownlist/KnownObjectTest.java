package com.aionemu.gameserver.world.knownlist;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.controllers.VisibleObjectController;
import com.aionemu.gameserver.model.animations.ObjectDeleteAnimation;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;

/**
 * {@link KnownObject#sees} remembers the entry it found, so it must notice each change that a new lookup would notice.
 */
class KnownObjectTest {

	private final TestObject viewer = new TestObject(1), target = new TestObject(2);

	@BeforeEach
	void letBothKnowEachOther() {
		viewer.getKnownList().add(target);
		target.getKnownList().add(viewer);
	}

	@Test
	void followsVisibilityChanges() {
		assertSees(true);
		viewer.canSee = false;
		viewer.getKnownList().updateVisibleObject(target);
		assertSees(false);
		viewer.canSee = true;
		viewer.getKnownList().updateVisibleObject(target);
		assertSees(true);
	}

	@Test
	void dependsOnTheViewerOnly() {
		target.canSee = false;
		target.getKnownList().updateVisibleObject(viewer);
		assertSees(true);
	}

	@Test
	void findsTheViewersEntryIfItIsAddedLater() {
		TestObject newViewer = new TestObject(3);
		target.getKnownList().add(newViewer);
		KnownObject entry = target.getEntry(newViewer);
		assertFalse(entry.sees(target));
		newViewer.getKnownList().add(target);
		assertTrue(entry.sees(target));
	}

	@Test
	void looksUpAgainAfterTheViewersEntryWasReplaced() {
		assertSees(true);
		KnownObject entry = target.getEntry(viewer);
		viewer.getKnownList().clear(ObjectDeleteAnimation.NONE);
		assertNull(target.getEntry(viewer));
		assertFalse(entry.sees(target));
		viewer.getKnownList().add(target);
		assertTrue(entry.sees(target));
	}

	@Test
	void seesAgainAfterBothForgotEachOther() {
		assertSees(true);
		target.getKnownList().clear(ObjectDeleteAnimation.NONE);
		letBothKnowEachOther();
		assertSees(true);
	}

	private void assertSees(boolean expected) {
		assertEquals(expected, viewer.getKnownList().sees(target));
		assertEquals(expected, target.getEntry(viewer).sees(target));
	}

	private static class TestObject extends VisibleObject {

		boolean canSee = true;

		TestObject(int objectId) {
			super(objectId, new VisibleObjectController<>() {}, null, null, null);
			setKnownlist(new KnownList(this));
		}

		KnownObject getEntry(VisibleObject object) {
			return getKnownList().stream().filter(o -> o.get() == object).findAny().orElse(null);
		}

		@Override
		public boolean canSee(VisibleObject object) {
			return canSee;
		}

		@Override
		public String getName() {
			return "test";
		}
	}
}
