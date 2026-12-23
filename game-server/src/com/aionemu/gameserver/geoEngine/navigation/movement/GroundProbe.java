package com.aionemu.gameserver.geoEngine.navigation.movement;

/**
 * World queries the walk step needs. The caller supplies them; the step does not implement them.
 */
public interface GroundProbe {

	/**
	 * Nearest hit on the segment from {@code from} to {@code to}. Returns the hit point, or null when the segment is free or shorter
	 * than {@code minLength}. Objects with {@code ignoreId} are not hit.
	 */
	float[] nearestHit(float[] from, float[] to, int ignoreId, float minLength);

	/**
	 * Ground point found from {@code checkZ} at (x, y). Returns {x, y, z}, or null when there is no ground. The z is the ground height
	 * found, not {@code checkZ}. A caller that needs the ground height reads index 2.
	 */
	float[] groundAt(float x, float y, float checkZ);
}
