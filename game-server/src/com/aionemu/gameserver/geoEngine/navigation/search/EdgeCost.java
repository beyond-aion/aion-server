package com.aionemu.gameserver.geoEngine.navigation.search;

import com.aionemu.gameserver.geoEngine.navigation.model.Graph;

/**
 * Edge costs in centimetres, shared by the node search and the link walk, and the cardinal step
 * both of them take. A footprint failure costs 200 in place of the distance, a creature 500, else the 3D length. Closed doors are
 * baked blocked nodes, so they have no edge cost of their own.
 */
final class EdgeCost {

	static final float FOOTPRINT_COST = 200f, CREATURE_COST = 500f;
	private static final float CENTIMETRES_PER_METRE = 100f;
	// Directions of the footprint check in the original's order (doc §5, step 2).
	private static final int[] FOOTPRINT_DIRECTIONS = {0, 2, 1, 3};

	private final Graph graph;
	private final EdgeObstacles obstacles;
	private final int footprintSteps;

	/**
	 * @param footprintSteps steps checked in each footprint direction; 0 switches the footprint check off
	 */
	EdgeCost(Graph graph, EdgeObstacles obstacles, int footprintSteps) {
		this.graph = graph;
		this.obstacles = obstacles;
		this.footprintSteps = footprintSteps;
	}

	/**
	 * The cost of the edge from a node to a point, where the point is the centre of the target node. The footprint of the from node is
	 * checked first, then a creature, and the footprint failure replaces the distance instead of adding to it.
	 */
	float cost(int fromNode, float[] from, float[] to) {
		return cost(from, to, footprintFree(fromNode));
	}

	/**
	 * The cost of an edge once its footprint result is known: a failed footprint costs {@link #FOOTPRINT_COST} in place of the distance, a
	 * creature {@link #CREATURE_COST}, else the 3D length. The caller passes the footprint result, so one result serves all edges of a node.
	 *
	 * @param footprintFree the result of {@link #footprintFree} for the from node
	 */
	float cost(float[] from, float[] to, boolean footprintFree) {
		if (!footprintFree) {
			return FOOTPRINT_COST;
		}
		if (obstacles.creatureAt(to)) {
			return CREATURE_COST;
		}
		return distance(from, to) * CENTIMETRES_PER_METRE;
	}

	/**
	 * The neighbour after one cardinal step, or -1. A node that the caller reports as blocked is never entered (see
	 * {@link EdgeObstacles#blocked}).
	 */
	int step(int node, int direction) {
		int neighbour = graph.neighbour(node, direction);
		return neighbour < 0 || obstacles.blocked(neighbour) ? -1 : neighbour;
	}

	/**
	 * Whether the footprint of the node is free. Always true when the footprint check is switched off. The result depends only on the
	 * node and on the blocked nodes, which do not change during one search, so the caller may keep it for the node.
	 */
	boolean footprintFree(int node) {
		if (footprintSteps <= 0) {
			return true;
		}
		for (int direction : FOOTPRINT_DIRECTIONS) {
			int cell = node;
			for (int i = 0; i < footprintSteps && cell >= 0; i++) {
				cell = step(cell, direction);
			}
			if (cell < 0) {
				return false;
			}
		}
		return true;
	}

	private static float distance(float[] a, float[] b) {
		float dx = a[0] - b[0], dy = a[1] - b[1], dz = a[2] - b[2];
		return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
	}
}
