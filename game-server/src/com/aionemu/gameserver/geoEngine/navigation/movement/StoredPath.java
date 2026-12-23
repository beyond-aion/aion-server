package com.aionemu.gameserver.geoEngine.navigation.movement;

/**
 * The path an NPC stores between calls: the waypoints, the index of the waypoint being walked to, and the end point. The walk step changes the index in place. The end point is kept
 * apart from the waypoints.
 */
public final class StoredPath {

	private final float[][] points;
	private final float[] end;
	private int index;

	/**
	 * A path with index 0.
	 *
	 * @param points waypoints {x, y, z}
	 * @param end    end point {x, y, z}
	 */
	public StoredPath(float[][] points, float[] end) {
		this.points = points;
		this.end = end;
	}

	/**
	 * A path with index 0 whose end is its last waypoint. The path of a search result has no end field of its own.
	 * A path without waypoints has no end.
	 */
	public StoredPath(float[][] points) {
		this(points, points.length == 0 ? null : points[points.length - 1].clone());
	}

	/** Waypoints {x, y, z}. */
	public float[][] points() {
		return points;
	}

	/** End point {x, y, z}. */
	public float[] end() {
		return end;
	}

	/** Index of the waypoint being walked to. */
	public int index() {
		return index;
	}

	public void setIndex(int index) {
		this.index = index;
	}
}
