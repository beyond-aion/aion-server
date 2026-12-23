package com.aionemu.gameserver.geoEngine.navigation;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntPredicate;

/**
 * The baked blocked-node cache of one graph. A key {@code type:id} names a despawnable object (the geobuilder's entry type and id),
 * and its value holds the nodes that the object blocks while it is active. {@link ActivityCheck} decides which keys are active in an
 * instance. The parsed keys never change, so one instance serves concurrent searches.
 *
 * <p>The snapshot of each instance is cached until its activity changes. {@link #invalidateInstance} marks a change in one instance,
 * {@link #invalidate} a change in all instances (the GeoService of the world calls them on every change). {@link #removeInstance} drops
 * the cache of a destroyed instance. An instance that does not exist, according to {@code instanceExists}, is never cached: its snapshot
 * is built on every call, so a search that runs after the instance was destroyed does not leave a cache entry behind.
 */
public final class BlockedNodes {

	private static final int[] NONE = new int[0];

	private final ActivityCheck check;
	private final IntPredicate instanceExists;
	/** The parsed keys, one entry per key at the same index: the despawnable type, its id and the sorted nodes it blocks. */
	private final int[] keyTypes;
	private final int[] keyIds;
	private final int[][] keyNodes;
	/** Counts the changes of all instances. A snapshot is valid only while its all-version equals this counter. */
	private final AtomicInteger allVersion = new AtomicInteger();
	/** The cached state per instance id. Instance ids are never reused, so the entry of a removed instance is not read again. */
	private final Map<Integer, BlockedInstance> instances = new ConcurrentHashMap<>();

	/**
	 * @param masks          the baked keys {@code type:id} with the nodes each one blocks. A key that does not have this form is left out.
	 * @param check          decides which keys are active in an instance
	 * @param instanceExists tells whether an instance id still names a live instance. Only live instances are cached.
	 */
	public BlockedNodes(Map<String, int[]> masks, ActivityCheck check, IntPredicate instanceExists) {
		this.check = check;
		this.instanceExists = instanceExists;
		int[] types = new int[masks.size()];
		int[] ids = new int[masks.size()];
		int[][] nodes = new int[masks.size()][];
		int count = 0;
		for (Map.Entry<String, int[]> entry : masks.entrySet()) {
			String key = entry.getKey();
			int colon = key == null ? -1 : key.indexOf(':');
			if (colon < 0 || entry.getValue() == null)
				continue;
			try {
				types[count] = Integer.parseInt(key.substring(0, colon));
				ids[count] = Integer.parseInt(key.substring(colon + 1));
			} catch (NumberFormatException e) {
				continue;
			}
			nodes[count] = entry.getValue().clone();
			Arrays.sort(nodes[count]);
			count++;
		}
		keyTypes = Arrays.copyOf(types, count);
		keyIds = Arrays.copyOf(ids, count);
		keyNodes = Arrays.copyOf(nodes, count);
	}

	/**
	 * The blocked nodes of the instance, as one sorted union. Build it once per search and query it per node. The union is reused until
	 * the activity of the instance changes, see {@link #invalidate} and {@link #invalidateInstance}. Both versions are read before the
	 * activity, so a snapshot is never accepted for a state that changed after it was built. An instance that does not exist is not
	 * cached, so its snapshot is built on every call.
	 */
	public BlockedSnapshot forInstance(int instanceId) {
		BlockedInstance entry = instances.computeIfAbsent(instanceId, id -> instanceExists.test(id) ? new BlockedInstance() : null);
		if (entry == null)
			return new BlockedSnapshot(allVersion.get(), 0, activeNodes(instanceId));
		int builtAllVersion = allVersion.get();
		int builtVersion = entry.version();
		BlockedSnapshot cached = entry.snapshot();
		if (cached != null && cached.allVersion() == builtAllVersion && cached.version() == builtVersion)
			return cached;
		BlockedSnapshot snapshot = new BlockedSnapshot(builtAllVersion, builtVersion, activeNodes(instanceId));
		entry.store(snapshot);
		return snapshot;
	}

	/**
	 * Marks the activity of the despawnable objects as changed in all instances, so the next {@link #forInstance} call builds each snapshot
	 * again. Call it after every change that the activity check reads and that is not bound to one instance.
	 */
	public void invalidate() {
		allVersion.incrementAndGet();
	}

	/**
	 * Marks the activity of the despawnable objects as changed in one instance, so its next {@link #forInstance} call builds the snapshot
	 * again. The snapshots of the other instances stay cached. Call it after every change that the activity check reads for this instance.
	 */
	public void invalidateInstance(int instanceId) {
		BlockedInstance entry = instances.get(instanceId);
		if (entry != null)
			entry.invalidate();
	}

	/**
	 * Drops the cached state of a destroyed instance. A search that still holds its entry writes into an object that is no longer read.
	 * Call it once the instance is gone for good. A later {@link #forInstance} call for an instance that no longer exists builds its
	 * snapshot without caching it.
	 */
	public void removeInstance(int instanceId) {
		instances.remove(instanceId);
	}

	/** The nodes of all keys that are active in the instance: sorted, each node once. */
	private int[] activeNodes(int instanceId) {
		boolean[] active = new boolean[keyNodes.length];
		int total = 0;
		for (int key = 0; key < keyNodes.length; key++) {
			active[key] = check.isActive(keyTypes[key], keyIds[key], instanceId);
			if (active[key])
				total += keyNodes[key].length;
		}
		if (total == 0)
			return NONE;
		int[] union = new int[total];
		int filled = 0;
		for (int key = 0; key < keyNodes.length; key++) {
			if (active[key]) {
				System.arraycopy(keyNodes[key], 0, union, filled, keyNodes[key].length);
				filled += keyNodes[key].length;
			}
		}
		Arrays.sort(union);
		int size = 0;
		for (int i = 0; i < union.length; i++) {
			if (size == 0 || union[i] != union[size - 1])
				union[size++] = union[i];
		}
		return Arrays.copyOf(union, size);
	}
}
