package com.aionemu.gameserver.geoEngine.navigation.search;

import com.aionemu.gameserver.geoEngine.navigation.model.Graph;

/**
 * Link walk: a Bresenham line over the half-metre cells from one node to another, along the grid
 * neighbours. A step that costs 500 or more (a creature) stops the walk, and so does a blocked node. A node of an open sector
 * that holds both ends ends the walk as a success at once, whatever lies between.
 */
public final class LinkWalk {

	// Edge cost from which the link walk gives up (doc §6).
	private static final float STOP_COST = 500f;

	private LinkWalk() {
	}

	/**
	 * Whether both points map to nodes and the link walk joins the two nodes: the graph part of the shortcut test.
	 * The direct walk check is not part of it. The footprint of the edge costs is 0: the last argument of the original's link
	 * walk call is taken as the footprint steps, which is not proven.
	 *
	 * @param obstacles creatures and blocked nodes for the edge costs
	 */
	public static boolean isWalkable(Graph graph, EdgeObstacles obstacles, float[] from, float[] to) {
		int a = graph.nodeAt(from);
		if (a < 0) {
			return false;
		}
		int b = graph.nodeAt(to);
		return b >= 0 && isWalkable(graph, new EdgeCost(graph, obstacles, 0), a, b);
	}

	/**
	 * Whether the grid line from node a to node b is walkable.
	 */
	static boolean isWalkable(Graph graph, EdgeCost costs, int a, int b) {
		if (a == b) {
			return true;
		}
		float[] pa = position(graph, a), pb = position(graph, b);
		int dx = cell(pb[0]) - cell(pa[0]), dy = cell(pb[1]) - cell(pa[1]);
		int dirX = dx < 0 ? 2 : 0;
		dx = Math.abs(dx);
		int dirY = dy < 0 ? 3 : 1;
		dy = Math.abs(dy);
		int major, minor, steps, twoMinor, err, diagDelta;
		if (dx < dy) {
			major = dirY;
			minor = dirX;
			steps = dy;
			twoMinor = 2 * dx;
			err = 2 * dx - dy;
			diagDelta = dx - dy;
		} else {
			major = dirX;
			minor = dirY;
			steps = dx;
			twoMinor = 2 * dy;
			err = 2 * dy - dx;
			diagDelta = dy - dx;
		}
		long sectorOfB = graph.sectorOf(b);
		int cur = a;
		while (--steps >= 0) {
			if (graph.sectorOf(cur) == sectorOfB && graph.isOpenSector(cur)) {
				return true;
			}
			if (err <= 0) {
				int next = costs.step(cur, major);
				if (next < 0 || costs.cost(cur, position(graph, cur), position(graph, next)) >= STOP_COST) {
					return false;
				}
				cur = next;
				err += twoMinor;
			} else {
				// Diagonal: chain 1 goes major then minor, chain 2 goes minor then major. Both must exist, and the target is the end of
				// chain 2. Its cost is one edge from cur, not the sum of the two halves.
				int first = costs.step(cur, major);
				if (first < 0 || costs.step(first, minor) < 0) {
					return false;
				}
				int second = costs.step(cur, minor);
				if (second < 0) {
					return false;
				}
				int target = costs.step(second, major);
				if (target < 0 || costs.cost(cur, position(graph, cur), position(graph, target)) >= STOP_COST) {
					return false;
				}
				cur = target;
				err += 2 * diagDelta;
			}
		}
		return cur == b;
	}

	private static float[] position(Graph graph, int node) {
		float[] position = new float[3];
		graph.writePosition(node, position);
		return position;
	}

	/**
	 * Half-metre cell index of a cell centre (cells are 0.5 m, the centre is at 0.25 m offset).
	 */
	private static int cell(float coordinate) {
		return (int) Math.floor(coordinate * 2);
	}
}
