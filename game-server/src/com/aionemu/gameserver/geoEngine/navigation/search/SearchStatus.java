package com.aionemu.gameserver.geoEngine.navigation.search;

/**
 * Outcome of {@link PathSearch#find} and {@link PathSearch#findRoute}.
 * {@link #NODE_PATH}, {@link #DIRECT} and {@link #PARTIAL} give a route; every other value is a failure.
 */
public enum SearchStatus {
	/** A node path from the start node to the goal node. */
	NODE_PATH,
	/** A two-point path from the exact start to the exact goal, accepted by the walk checks without a search. */
	DIRECT,
	/**
	 * A two-point path from the exact start to a stop point. The start does not map to a node and the walk to the goal is blocked after
	 * some progress; the stop point is the last point the walk reached. No node search runs from the stop point.
	 */
	PARTIAL,
	/** Start or goal lies outside the map. */
	OUTSIDE_WORLD,
	/** Start and goal are the same point within {@link PathSearch#SAME_POINT_TOLERANCE} on every axis. */
	SAME_POINT,
	/** The point is not on the navigation graph and the direct walk from start to goal is blocked. */
	NOT_WALKABLE,
	/** The goal does not map to a node of the graph. */
	GOAL_NOT_MAPPED,
	/** The open list ran out before the goal was reached. */
	NOT_FOUND,
	/** The 49999 pops were used up before the goal was reached. */
	POP_LIMIT,
	/** The node path has more than 20000 nodes, which the path builder refuses. Only set by {@link PathSearch#findRoute}. */
	CHAIN_TOO_LONG
}
