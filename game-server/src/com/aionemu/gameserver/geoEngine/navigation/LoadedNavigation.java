package com.aionemu.gameserver.geoEngine.navigation;

import java.util.Map;

import com.aionemu.gameserver.geoEngine.navigation.model.Graph;

/**
 * A navigation file as loaded: the graph of the map and its baked blocked-node keys. The keys are handed to {@link BlockedNodes} when the
 * map is set up, so the graph keeps no copy of them.
 */
public record LoadedNavigation(Graph graph, Map<String, int[]> blockedNodes) {
}
