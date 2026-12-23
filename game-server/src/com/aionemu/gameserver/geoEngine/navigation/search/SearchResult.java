package com.aionemu.gameserver.geoEngine.navigation.search;

/**
 * Result of a path search.
 *
 * @param status the outcome
 * @param nodes  the node ids from the start node to the goal node, only for {@link SearchStatus#NODE_PATH}; empty otherwise
 * @param cost   the summed edge costs of the node path in centimetres, only for {@link SearchStatus#NODE_PATH}; 0 otherwise
 * @param stop   the stop point, only for {@link SearchStatus#PARTIAL}; null otherwise
 * @param points the route points, only from {@link PathSearch#findRoute}: from the exact start to the exact goal, or to the stop point
 *               for {@link SearchStatus#PARTIAL}; empty for a failure. Null from {@link PathSearch#find}, which stops at the node path.
 */
public record SearchResult(SearchStatus status, int[] nodes, float cost, float[] stop, float[][] points) {

	/** A result of the node search without a stop point. */
	public SearchResult(SearchStatus status, int[] nodes, float cost) {
		this(status, nodes, cost, null, null);
	}

	/** A result of the node search with a stop point. */
	public SearchResult(SearchStatus status, int[] nodes, float cost, float[] stop) {
		this(status, nodes, cost, stop, null);
	}

	/** This result with its route points. */
	SearchResult withPoints(SearchStatus routeStatus, float[][] routePoints) {
		return new SearchResult(routeStatus, nodes, cost, stop, routePoints);
	}
}
