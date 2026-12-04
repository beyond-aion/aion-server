package com.aionemu.gameserver.geoEngine.navigation.search;

/**
 * The point a walk step reaches: {@link #point()} is the target when the walk is {@link #clear()},
 * otherwise the last ground point the walk reached (see {@link WalkChecks#walkStop}).
 *
 * @param clear true when the whole walk is free
 * @param point the point the walk reaches
 */
public record WalkStop(boolean clear, float[] point) {
}
