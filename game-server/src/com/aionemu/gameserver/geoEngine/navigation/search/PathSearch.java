package com.aionemu.gameserver.geoEngine.navigation.search;

import com.aionemu.gameserver.geoEngine.navigation.model.Graph;
import com.aionemu.gameserver.utils.PositionUtil;

/**
 * Point-to-point search over a navigation {@link Graph}: A* with its endpoint mapping.
 * Only ground walkers are covered.
 * The link walk ({@link LinkWalk}, doc §6) runs on the same edge costs ({@link EdgeCost}). The movement check comes in through
 * {@link WalkChecks}, obstacles through {@link EdgeObstacles}.
 */
public final class PathSearch {

	// Pre-decremented counter, so the loop pops at most 49999 times. Closed nodes are never reopened and a
	// node holds one pool slot, so pops never exceed the pool capacity and this limit is not reached in practice.
	private static final int POP_COUNTER_START = 50000;
	// Search sphere: squared radius max(2500, 2 d^2) around start and goal.
	public static final float MIN_SPHERE_RADIUS_SQUARED = 2500f;
	private static final float SPHERE_DISTANCE_FACTOR = 2f;
	// From 100 m on (squared distance 10000) no grid search runs; only the direct walk and its link walk count.
	private static final float DIRECT_ONLY_DISTANCE_SQUARED = 10000f;
	// An open node is recalculated only if its g exceeds the parent's g by more than this.
	private static final float REOPEN_THRESHOLD = 50f;
	// An edge that costs CLOSE_COST or more closes the new node, except for the goal.
	private static final float CLOSE_COST = 2000f;
	private static final float CENTIMETRES_PER_METRE = 100f;
	// Start and goal count as the same point within this tolerance on every axis.
	private static final float SAME_POINT_TOLERANCE = 1e-4f;
	// A stop point within this distance of the start on every axis is no movement. The 1.5 m of NpcNavigator is a different rule.
	private static final float STOP_TOLERANCE = 1e-4f;
	// Diagonal moves as (x direction, y direction) {0,2,0,2} (a direction) and {1,1,3,3} (b direction).
	// Both chains must succeed: chain 1 goes x first, chain 2 goes y first and its end is the target.
	private static final int[][] DIAGONALS = {{0, 1}, {2, 1}, {0, 3}, {2, 3}};
	private static final int[] NO_NODES = new int[0];
	private static final float[][] NO_POINTS = new float[0][];
	// One pool per thread, reused by the searches of that thread.
	private static final ThreadLocal<SearchPool> THREAD_POOLS = ThreadLocal.withInitial(SearchPool::new);

	private final Graph graph;
	private final int worldId;
	private final float[] start, goal;
	private final EdgeCost costs;
	private final WalkChecks walks;
	private SearchPool pool;
	/** The neighbour of the node being expanded in each cardinal direction, or -1. Filled by {@link #expand}. */
	private final int[] cardinals = new int[4];
	/** The slot whose footprint is in {@link #footprintFree}, or -1. Each slot is expanded once, so this holds one footprint per expansion. */
	private int footprintSlot = -1;
	private boolean footprintFree;
	private float sphereRadiusSquared;
	private int goalNode;

	private PathSearch(Graph graph, int worldId, float[] start, float[] goal, int footprintSteps, EdgeObstacles obstacles, WalkChecks walks) {
		this.graph = graph;
		this.worldId = worldId;
		this.start = start;
		this.goal = goal;
		this.costs = new EdgeCost(graph, obstacles, footprintSteps);
		this.walks = walks;
	}

	/**
	 * Searches the path from the start point to the goal point. Only the raster search uses the pool of the calling thread.
	 * A nested raster search gets a fresh pool while that pool is already in use.
	 *
	 * @param worldId        id of the map the graph belongs to; a start or goal outside the map fails with {@link SearchStatus#OUTSIDE_WORLD}
	 * @param footprintSteps steps checked in each of the four directions from the start node of an edge; 0 switches the footprint
	 *                       check off. The original derives it from the NPC's radius, which is 1 for NPCs.
	 * @param obstacles      doors and creatures for the edge costs
	 * @param walks          the movement check (direct walk) of the walk step; the link walk is computed here
	 */
	public static SearchResult find(Graph graph, int worldId, float[] start, float[] goal, int footprintSteps, EdgeObstacles obstacles, WalkChecks walks) {
		return new PathSearch(graph, worldId, start, goal, footprintSteps, obstacles, walks).run();
	}

	/**
	 * Finds the route from the start point to the goal point: the node search {@link #find}, then {@link PathBuilder} for a node path.
	 * A direct walk is a two-point route. A start that does not map to a node and a walk blocked after some progress give a two-point
	 * route to the stop point (doc §4, step 4). A node path of more than {@link PathBuilder#MAX_CHAIN_NODES} nodes fails with
	 * {@link SearchStatus#CHAIN_TOO_LONG}.
	 *
	 * @return the result with its {@link SearchResult#points()}; they are empty for a failure
	 */
	public static SearchResult findRoute(Graph graph, int worldId, float[] start, float[] goal, int footprintSteps, EdgeObstacles obstacles,
			WalkChecks walks) {
		SearchResult result = find(graph, worldId, start, goal, footprintSteps, obstacles, walks);
		switch (result.status()) {
			case DIRECT:
				return result.withPoints(SearchStatus.DIRECT, new float[][] {start.clone(), goal.clone()});
			case PARTIAL:
				return result.withPoints(SearchStatus.PARTIAL, new float[][] {start.clone(), result.stop().clone()});
			case NODE_PATH:
				float[][] points = PathBuilder.build(graph, result.nodes(), start, goal, obstacles, walks, footprintSteps);
				return points == null ? result.withPoints(SearchStatus.CHAIN_TOO_LONG, NO_POINTS) : result.withPoints(SearchStatus.NODE_PATH, points);
			default:
				return result.withPoints(result.status(), NO_POINTS);
		}
	}

	private SearchResult run() {
		if (!insideWorld(start) || !insideWorld(goal)) {
			return failure(SearchStatus.OUTSIDE_WORLD);
		}
		if (Math.abs(start[0] - goal[0]) <= SAME_POINT_TOLERANCE && Math.abs(start[1] - goal[1]) <= SAME_POINT_TOLERANCE
				&& Math.abs(start[2] - goal[2]) <= SAME_POINT_TOLERANCE) {
			return failure(SearchStatus.SAME_POINT);
		}
		float distanceSquared = squaredDistance(start, goal);
		if (distanceSquared >= DIRECT_ONLY_DISTANCE_SQUARED) {
			return directOrFailure();
		}
		int startNode = graph.nodeAt(start);
		if (startNode < 0) {
			return unmappedStart();
		}
		goalNode = graph.nodeAt(goal);
		if (goalNode < 0) {
			return failure(SearchStatus.GOAL_NOT_MAPPED);
		}
		if (LinkWalk.isWalkable(graph, costs, startNode, goalNode) && walks.directWalk(start, goal)) {
			return new SearchResult(SearchStatus.DIRECT, NO_NODES, 0f);
		}
		sphereRadiusSquared = Math.max(MIN_SPHERE_RADIUS_SQUARED, SPHERE_DISTANCE_FACTOR * distanceSquared);
		return raster(startNode);
	}

	/**
	 * Start not on the graph, within 100 m of the goal: runs the walk step from start to goal and keeps the point where it stops.
	 * A clear walk is the direct route. A blocked walk gives the two-point route from start to stop, unless the stop lies
	 * within {@link #STOP_TOLERANCE} of the start on every axis, which fails. No node search runs from the stop point.
	 */
	private SearchResult unmappedStart() {
		WalkStop walk = walks.walkStop(start, goal);
		if (walk.clear()) {
			return new SearchResult(SearchStatus.DIRECT, NO_NODES, 0f);
		}
		if (sameAsStart(walk.point())) {
			return failure(SearchStatus.NOT_WALKABLE);
		}
		return new SearchResult(SearchStatus.PARTIAL, NO_NODES, 0f, walk.point());
	}

	private boolean sameAsStart(float[] point) {
		return Math.abs(point[0] - start[0]) < STOP_TOLERANCE && Math.abs(point[1] - start[1]) < STOP_TOLERANCE
				&& Math.abs(point[2] - start[2]) < STOP_TOLERANCE;
	}

	/**
	 * Without a grid search only the direct walk decides. For a ground walker whose start maps to a node, the goal must
	 * map too and the link walk between the two nodes must succeed. A start that does not map skips the link walk.
	 */
	private SearchResult directOrFailure() {
		int startNode = graph.nodeAt(start);
		if (startNode >= 0 && walks.usesLinkWalk()) {
			int goalNode = graph.nodeAt(goal);
			if (goalNode < 0) {
				return failure(SearchStatus.GOAL_NOT_MAPPED);
			}
			if (!LinkWalk.isWalkable(graph, costs, startNode, goalNode)) {
				return failure(SearchStatus.NOT_WALKABLE);
			}
		}
		return walks.directWalk(start, goal) ? new SearchResult(SearchStatus.DIRECT, NO_NODES, 0f) : failure(SearchStatus.NOT_WALKABLE);
	}

	private SearchResult raster(int startNode) {
		SearchPool threadPool = THREAD_POOLS.get();
		pool = threadPool.inUse ? new SearchPool() : threadPool;
		pool.inUse = true;
		try {
			pool.reset();
			return searchNodes(startNode);
		} finally {
			pool.inUse = false;
		}
	}

	private SearchResult searchNodes(int startNode) {
		int startSlot = addNode(startNode);
		pool.g[startSlot] = 0f;
		pool.f[startSlot] = heuristic(startSlot);
		pool.insert(startSlot);
		int remaining = POP_COUNTER_START;
		while (--remaining != 0) {
			int slot = pool.pop();
			if (slot < 0) {
				return failure(SearchStatus.NOT_FOUND);
			}
			pool.closed[slot] = true;
			expand(slot);
			// The goal is recognised after its node was expanded, as in the original.
			if (pool.nodeIds[slot] == goalNode) {
				return path(slot);
			}
		}
		return failure(SearchStatus.POP_LIMIT);
	}

	/**
	 * Expansion order: the four cardinal neighbours, then the diagonals. Each cardinal step is computed once and
	 * kept in {@link #cardinals} for the diagonals. The steps do not depend on the pool, so computing them first changes no order.
	 */
	private void expand(int slot) {
		int node = pool.nodeIds[slot];
		for (int direction = 0; direction < 4; direction++) {
			cardinals[direction] = step(node, direction);
		}
		for (int direction = 0; direction < 4; direction++) {
			int neighbour = cardinals[direction];
			if (neighbour >= 0) {
				consider(slot, neighbour);
			}
		}
		for (int[] diagonal : DIAGONALS) {
			int target = diagonalTarget(diagonal[0], diagonal[1]);
			if (target >= 0) {
				consider(slot, target);
			}
		}
	}

	/**
	 * The target of a diagonal move, or -1, from the cardinal steps of the node in {@link #cardinals}.
	 * Both chains (x first, y first) must complete, and the target is the end of chain 2, the one that goes y first.
	 */
	private int diagonalTarget(int xDirection, int yDirection) {
		int xFirst = cardinals[xDirection], yFirst = cardinals[yDirection];
		if (xFirst < 0 || yFirst < 0) {
			return -1;
		}
		int target = step(yFirst, xDirection);
		return target >= 0 && step(xFirst, yDirection) >= 0 ? target : -1;
	}

	/**
	 * Offers the neighbour to the search: a known open node may be relinked. A new node (state 0)
	 * is closed when it lies outside the sphere or its edge costs 2000 or more. The goal is the exception
	 * to the cost rule: with 2000 or more it is neither opened nor closed but stays unvisited, so a
	 * later neighbour with a cheaper edge can still open it
	 */
	private void consider(int parent, int node) {
		int slot = pool.slotOf(node);
		if (slot >= 0) {
			if (pool.closed[slot]) {
				return;
			}
			if (pool.open[slot]) {
				relink(parent, slot);
				return;
			}
			// Unvisited: the goal kept its slot after an edge of 2000 or more, and is handled as a new node again.
		} else {
			slot = addNode(node);
			if (slot < 0) {
				return;
			}
		}
		if (!insideSphere(pool.positions[slot])) {
			pool.closed[slot] = true;
			return;
		}
		float cost = edgeCost(parent, slot);
		if (cost >= CLOSE_COST) {
			if (node != goalNode) {
				pool.closed[slot] = true;
			}
			return;
		}
		pool.parent[slot] = parent;
		pool.g[slot] = pool.g[parent] + cost;
		pool.f[slot] = pool.g[slot] + heuristic(slot);
		pool.insert(slot);
	}

	/**
	 * An open node is recalculated only if its g exceeds the parent's g by more than REOPEN_THRESHOLD,
	 * and it is moved only when the new g is lower
	 */
	private void relink(int parent, int slot) {
		if (pool.g[slot] <= pool.g[parent] + REOPEN_THRESHOLD) {
			return;
		}
		float g = pool.g[parent] + edgeCost(parent, slot);
		if (g < pool.g[slot]) {
			pool.unlink(slot);
			pool.parent[slot] = parent;
			pool.g[slot] = g;
			pool.f[slot] = g + heuristic(slot);
			pool.insert(slot);
		}
	}

	/**
	 * The node after one cardinal step, or -1; see {@link EdgeCost#step}.
	 */
	private int step(int node, int direction) {
		return costs.step(node, direction);
	}

	/**
	 * Edge cost between two slots (see {@link EdgeCost#cost}). The footprint of the parent slot is taken from
	 * {@link #footprintFreeOf}, so it is evaluated only when needed.
	 */
	private float edgeCost(int from, int to) {
		return costs.cost(pool.positions[from], pool.positions[to], footprintFreeOf(from));
	}

	/**
	 * Whether the footprint of the node in the slot is free. It is evaluated once per slot, which is once per expansion of that node.
	 */
	private boolean footprintFreeOf(int slot) {
		if (slot != footprintSlot) {
			footprintFree = costs.footprintFree(pool.nodeIds[slot]);
			footprintSlot = slot;
		}
		return footprintFree;
	}

	/**
	 * Estimate to the exact goal in centimetres ( h = |node position - exact end| * 100).
	 */
	private float heuristic(int slot) {
		return distance(pool.positions[slot], goal) * CENTIMETRES_PER_METRE;
	}

	private boolean insideSphere(float[] point) {
		return squaredDistance(point, start) <= sphereRadiusSquared || squaredDistance(point, goal) <= sphereRadiusSquared;
	}

	private int addNode(int node) {
		int slot = pool.add(node);
		if (slot >= 0) {
			graph.writePosition(node, pool.positions[slot]);
		}
		return slot;
	}

	private SearchResult path(int goalSlot) {
		int length = 0;
		for (int slot = goalSlot; slot >= 0; slot = pool.parent[slot]) {
			length++;
		}
		int[] nodes = new int[length];
		int index = length;
		for (int slot = goalSlot; slot >= 0; slot = pool.parent[slot]) {
			nodes[--index] = pool.nodeIds[slot];
		}
		return new SearchResult(SearchStatus.NODE_PATH, nodes, pool.g[goalSlot]);
	}

	private static SearchResult failure(SearchStatus status) {
		return new SearchResult(status, NO_NODES, 0f);
	}

	/** True when the point lies inside the map. A NaN coordinate is outside here, other than in {@link PositionUtil#isInsideMap}. */
	private boolean insideWorld(float[] point) {
		return PositionUtil.isInsideMap(worldId, point[0], point[1]) && !Float.isNaN(point[0] + point[1] + point[2]);
	}

	private static float squaredDistance(float[] a, float[] b) {
		float dx = a[0] - b[0], dy = a[1] - b[1], dz = a[2] - b[2];
		return dx * dx + dy * dy + dz * dz;
	}

	private static float distance(float[] a, float[] b) {
		return (float) Math.sqrt(squaredDistance(a, b));
	}
}
