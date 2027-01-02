package com.aionemu.gameserver.utils;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;

import org.junit.jupiter.api.Test;

class RequestThrottleTest {

	private final Queue<Runnable> intervals = new ArrayDeque<>();
	private final List<String> executed = new ArrayList<>();
	private final RequestThrottle throttle = new RequestThrottle(intervals::add);

	@Test
	void onlyTheNewestEarlyRequestRunsWhenTheIntervalEnds() {
		submit("a");
		submit("b");
		submit("c");
		assertEquals(List.of("a"), executed);

		endInterval();
		assertEquals(List.of("a", "c"), executed);
	}

	@Test
	void aDelayedRequestStartsANewInterval() {
		submit("a");
		submit("b");
		endInterval();
		submit("c");
		assertEquals(List.of("a", "b"), executed);

		endInterval();
		assertEquals(List.of("a", "b", "c"), executed);
	}

	@Test
	void aRequestAfterAnIdleIntervalRunsImmediately() {
		submit("a");
		endInterval();
		assertTrue(intervals.isEmpty());

		submit("b");
		assertEquals(List.of("a", "b"), executed);
	}

	@Test
	void aFailingRequestDoesNotBlockLaterOnes() {
		assertThrows(IllegalStateException.class, () -> throttle.submit(() -> {
			throw new IllegalStateException();
		}));
		endInterval();

		submit("a");
		assertEquals(List.of("a"), executed);
	}

	private void submit(String request) {
		throttle.submit(() -> executed.add(request));
	}

	private void endInterval() {
		intervals.remove().run();
	}
}
