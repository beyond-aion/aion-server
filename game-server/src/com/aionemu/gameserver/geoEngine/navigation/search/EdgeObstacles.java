package com.aionemu.gameserver.geoEngine.navigation.search;

/**
 * Obstacles of the search: blocked nodes and creatures that change edge costs. The search itself holds no world data, so the
 * caller supplies these, including the ignored object id of the moving NPC.
 */
public interface EdgeObstacles {

	/**
	 * Whether the node is blocked by a placeable right now.
	 */
	boolean blocked(int node);

	/**
	 * Whether a creature that the moving NPC avoids is at the node centre. Such an edge costs 500.
	 */
	boolean creatureAt(float[] point);
}
