package com.aionemu.gameserver.geoEngine.navigation;

/**
 * Decides whether a despawnable object is active in an instance. {@link BlockedNodes} asks it for every baked key.
 */
@FunctionalInterface
public interface ActivityCheck {

	/**
	 * @param type the geobuilder's entry type of the despawnable
	 * @param id   the id of the despawnable
	 */
	boolean isActive(int type, int id, int instanceId);
}
