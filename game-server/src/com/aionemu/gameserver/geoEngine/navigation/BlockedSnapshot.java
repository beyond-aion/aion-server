package com.aionemu.gameserver.geoEngine.navigation;

import java.util.Arrays;

/**
 * The blocked nodes of one instance, for queries during a search. Built by {@link BlockedNodes#forInstance}.
 */
public final class BlockedSnapshot {

	private final int allVersion;
	private final int version;
	private final int[] nodes;

	/**
	 * @param allVersion the version of {@link BlockedNodes} that counts the changes of all instances, read before the activity was checked
	 * @param version    the version of the instance, read before the activity was checked
	 * @param nodes      the blocked nodes: sorted, each node once
	 */
	BlockedSnapshot(int allVersion, int version, int[] nodes) {
		this.allVersion = allVersion;
		this.version = version;
		this.nodes = nodes;
	}

	int allVersion() {
		return allVersion;
	}

	int version() {
		return version;
	}

	public boolean isBlocked(int node) {
		if (nodes.length == 0)
			return false;
		return Arrays.binarySearch(nodes, node) >= 0;
	}
}
