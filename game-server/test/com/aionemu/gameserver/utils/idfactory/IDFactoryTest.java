package com.aionemu.gameserver.utils.idfactory;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

class IDFactoryTest {

	private static final long COOLDOWN_NANOS = IDFactory.RELEASE_COOLDOWN_NANOS;

	@Test
	void testDelayedReuseAfterCooldown() {
		AtomicLong clock = new AtomicLong(1_000_000L);
		IDFactory factory = new IDFactory(false, clock::get);

		int id1 = factory.nextId();
		int id2 = factory.nextId();
		assertEquals(3, factory.getUsedCount()); // includes reserved id 0

		factory.releaseId(id1);
		assertEquals(3, factory.getUsedCount()); // id1 remains reserved during cooldown

		// Still within cooldown: must not reuse id1
		clock.addAndGet(COOLDOWN_NANOS - 1);
		int id3 = factory.nextId();
		assertNotEquals(id1, id3);
		assertNotEquals(id2, id3);
		assertEquals(4, factory.getUsedCount());

		// Exactly at cooldown boundary: id1 is now eligible and reused
		clock.addAndGet(1);
		int reused = factory.nextId();
		assertEquals(id1, reused);
		assertEquals(4, factory.getUsedCount());
	}

	@Test
	void testDoubleReleaseWhileQuarantinedDoesNotDuplicate() {
		AtomicLong clock = new AtomicLong(0L);
		IDFactory factory = new IDFactory(false, clock::get);

		int id1 = factory.nextId();
		int id2 = factory.nextId();
		factory.releaseId(id1);
		factory.releaseId(id1); // duplicate release while quarantined
		assertEquals(3, factory.getUsedCount()); // id 0, id1 (cooling down), and id2

		clock.addAndGet(COOLDOWN_NANOS);
		assertEquals(id1, factory.nextId());
		int next = factory.nextId();
		assertNotEquals(id1, next);
		assertNotEquals(id2, next);
		assertEquals(4, factory.getUsedCount());
	}

	@Test
	void testQuarantineRingBufferGrowthAndDrain() {
		AtomicLong clock = new AtomicLong(0L);
		IDFactory factory = new IDFactory(false, clock::get);

		int count = 2500; // exceeds INITIAL_QUARANTINE_CAPACITY (1024)
		int[] allocated = new int[count];
		for (int i = 0; i < count; i++)
			allocated[i] = factory.nextId();

		// Release first 200 to advance head, then re-allocate after expiry, then grow while wrapped
		for (int i = 0; i < 200; i++)
			factory.releaseId(allocated[i]);
		clock.addAndGet(COOLDOWN_NANOS);
		for (int i = 0; i < 200; i++)
			allocated[i] = factory.nextId();

		for (int i = 0; i < count; i++)
			factory.releaseId(allocated[i]);
		assertEquals(count + 1, factory.getUsedCount()); // all still cooling down + id 0

		clock.addAndGet(COOLDOWN_NANOS);
		Set<Integer> reallocated = new HashSet<>();
		for (int i = 0; i < count; i++)
			assertTrue(reallocated.add(factory.nextId()), "Duplicate ID allocated after quarantine growth");
		assertEquals(count + 1, factory.getUsedCount());
	}

	@Test
	void testNanoTimeWrapAround() {
		AtomicLong clock = new AtomicLong(Long.MAX_VALUE - 10);
		IDFactory factory = new IDFactory(false, clock::get);

		int id1 = factory.nextId();
		factory.releaseId(id1);

		clock.addAndGet(COOLDOWN_NANOS - 1); // wraps negative, still 1ns before expiry
		assertNotEquals(id1, factory.nextId());

		clock.addAndGet(1); // now expired
		assertEquals(id1, factory.nextId());
	}

	@Test
	void testReleaseZeroIsIgnored() {
		AtomicLong clock = new AtomicLong(0L);
		IDFactory factory = new IDFactory(false, clock::get);

		factory.releaseId(0);
		clock.addAndGet(COOLDOWN_NANOS);
		assertEquals(1, factory.nextId());
		assertEquals(2, factory.getUsedCount());
	}
}
