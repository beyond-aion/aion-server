package com.aionemu.gameserver.geoEngine.navigation.model;

/**
 * One sector in the compact form that {@link Graph} keeps in memory and the search reads: terrain heights are resolved, links are shortened. It is
 * built from the {@link RawSector} of the file when a map is loaded. UNIFORM and DENSE sectors use {@code heights} (one value or 1024), {@code intraLinks}
 * (null: no link is cut) and the edge fields; SPARSE sectors use the record fields. Explicit and far links are sorted by
 * their index ({@code d * 32 + n} for edges, {@code record * 4 + d} for records).
 */
record Sector(int tileX, int tileY, int layer, SectorKind kind, int rules, int firstNodeId, float[] heights, byte[] intraLinks,
		byte[][] edgeLayers, byte[] explicitEdgeIndices, int[] explicitEdgeTargets, char[] cells, int[] recordZ, short[] links,
		int[] farLinkSlots, int[] farLinkTargets) {

	// A sparse record's cell inside its sector: x in the five low bits, y above.
	static final int CELL_Y_SHIFT = 5;
	static final int CELL_COORDINATE_MASK = RawSector.CELLS_PER_SIDE - 1;

	boolean isSparse() {
		return kind == SectorKind.SPARSE;
	}

	int cellX(int record) {
		return tileX * RawSector.CELLS_PER_SIDE + (cells[record] & CELL_COORDINATE_MASK);
	}

	int cellY(int record) {
		return tileY * RawSector.CELLS_PER_SIDE + (cells[record] >> CELL_Y_SHIFT);
	}
}
