package com.aionemu.gameserver.geoEngine.navigation.search;

import java.util.ArrayList;
import java.util.List;

import com.aionemu.gameserver.geoEngine.navigation.model.Graph;

/**
 * Turns a node chain into path points and smooths them:
 * exact start, the centres of the chain's nodes in between, exact end. A point is removed when the segment from its
 * predecessor to its successor is walkable.
 */
final class PathBuilder {

	// Longest node chain the original accepts (doc §7).
	static final int MAX_CHAIN_NODES = 20000;

private PathBuilder() {
	}

	/**
	 * The points of the smoothed route along the chain, from the exact start to the exact end, or null when the chain is longer than {@link #MAX_CHAIN_NODES}.
	 *
	 * @param nodes the chain from the start node to the goal node; a chain of one node or none gives just start and end
	 */
	static float[][] build(Graph graph, int[] nodes, float[] start, float[] end, EdgeObstacles obstacles, WalkChecks walks,
			int footprintSteps) {
		if (nodes.length > MAX_CHAIN_NODES) {
			return null;
		}
		List<float[]> points = new ArrayList<>(Math.max(nodes.length, 2));
		points.add(start.clone());
		for (int i = 1; i < nodes.length - 1; i++) {
			float[] centre = new float[3];
			graph.writePosition(nodes[i], centre);
			points.add(centre);
		}
		// The exact end replaces the goal node. For a chain of zero or one node this gives exactly two points.
		points.add(end.clone());
		smooth(graph, new EdgeCost(graph, obstacles, footprintSteps), walks, points);
		return points.toArray(float[][]::new);
	}

	/**
	 * Removes every point between two points whose connecting segment is walkable (doc §7). The anchor stays where it is, and the
	 * new neighbour is tested again.
	 */
	private static void smooth(Graph graph, EdgeCost costs, WalkChecks walks, List<float[]> points) {
		int i = 2;
		while (i < points.size()) {
			if (segmentWalkable(graph, costs, walks, points.get(i - 2), points.get(i))) {
				points.remove(i - 1);
			} else {
				i++;
			}
		}
	}

	/**
	 * Both points must map to nodes, then the link walk between those nodes and the direct walk must succeed.
	 */
	private static boolean segmentWalkable(Graph graph, EdgeCost costs, WalkChecks walks, float[] p, float[] q) {
		int from = graph.nodeAt(p), to = graph.nodeAt(q);
		if (from < 0 || to < 0) {
			return false;
		}
		return LinkWalk.isWalkable(graph, costs, from, to) && walks.directWalk(p, q);
	}
}
