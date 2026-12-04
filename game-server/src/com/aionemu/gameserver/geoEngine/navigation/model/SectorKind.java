package com.aionemu.gameserver.geoEngine.navigation.model;

/**
 * Storage form of one sector in the derived graph. Every kind except {@link #SPARSE} covers a 32x32 grid of cells.
 */
public enum SectorKind {
	/** All cells share one height and one kind (a single value is stored). */
	UNIFORM,
	/** A full 32x32 grid, with a height or kind per cell. */
	DENSE,
	/** Only the cells that carry a node, stored as records sorted by (x, y, z). */
	SPARSE
}
