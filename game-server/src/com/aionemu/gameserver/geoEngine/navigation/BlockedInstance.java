package com.aionemu.gameserver.geoEngine.navigation;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * The cached state of one instance in {@link BlockedNodes}: the last snapshot of the instance and the version that counts its activity
 * changes. A search that still holds this entry after its instance was removed writes into an object that nobody reads any more.
 */
final class BlockedInstance {

	/** Counts the activity changes of this instance. A snapshot is valid only while its version equals this counter. */
	private final AtomicInteger version = new AtomicInteger();
	private volatile BlockedSnapshot snapshot;

	int version() {
		return version.get();
	}

	BlockedSnapshot snapshot() {
		return snapshot;
	}

	void store(BlockedSnapshot built) {
		snapshot = built;
	}

	void invalidate() {
		version.incrementAndGet();
	}
}
