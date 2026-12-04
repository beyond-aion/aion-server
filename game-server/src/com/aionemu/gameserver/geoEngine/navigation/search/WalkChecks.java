package com.aionemu.gameserver.geoEngine.navigation.search;

/**
 * Movement check that belongs to the walk step, not to this search. The search only asks; the walk step decides.
 * The link walk is not part of it, because it only reads the graph and is computed by {@link LinkWalk}.
 */
public interface WalkChecks {

/**
	 * Movement check from one exact point to another, true when the move is free. It depends on the NPC's current state
	 * and comes with the NPC movement step.
	 */
	boolean directWalk(float[] from, float[] to);

	/**
	 * Movement check from {@code from} towards {@code to} that also returns where the walk stops.
	 * A clear walk stops at {@code to}. A blocked walk stops at the last ground point it reached, or at {@code from} when it reached none.
	 * The default has no stop information: a blocked walk stops at {@code from}. Implementations with a step walk override it.
	 */
	default WalkStop walkStop(float[] from, float[] to) {
		return directWalk(from, to) ? new WalkStop(true, to.clone()) : new WalkStop(false, from.clone());
	}

	/**
	 * True when the original runs the link walk for this walker before the direct walk: ground NPCs only.
	 * A flier skips it. Defaults to true.
	 */
	default boolean usesLinkWalk() {
		return true;
	}
}
