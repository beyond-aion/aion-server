package com.aionemu.gameserver.geoEngine.navigation.model;

/**
 * One sector exactly as stored in the {@code .nav} file ("raw"): large, with TERRAIN cells still unresolved. It exists only while a map is loaded,
 * {@link Graph} turns it into the compact {@link Sector} that the search reads and then drops it. Node ids of a sector are {@code firstNodeId + local index}: the cell index for
 * UNIFORM and DENSE sectors, the record index for SPARSE sectors.
 *
 * <p>Links are stored as node ids, never as byte offsets. UNIFORM and DENSE sectors keep one 4-bit mask per cell for links
 * into the same sector ({@code intraLinks}, bit d = direction d) and 4 x 32 edge links ({@code links}, index
 * {@code d * 32 + n}, n being the cell's coordinate along the edge) for links leaving the 16 m tile. SPARSE sectors keep
 * four links per record ({@code links}, index {@code local * 4 + d}).
 *
 * <p>{@code cellKinds} and {@code heights} hold the stored values, with TERRAIN cells still unresolved. {@link Graph}
 * keeps the compact form of each sector as {@link Sector}.
 *
 * <p>{@code rules} carries the two behaviours that the stored cells cannot express (see
 * {@link #RULE_OPEN} and {@link #RULE_WHOLE_CENTIMETRES}); SPARSE sectors have none.
 */
public record RawSector(
		int tileX,
		int tileY,
		int layer,
		SectorKind kind,
		int rules,
		int firstNodeId,
		int size,
		byte[] cellKinds,
		float[] heights,
		byte[] intraLinks,
		int[] links,
		int[] recordX,
		int[] recordY,
		int[] recordZ) {

	/** Cells per side of a sector: a sector covers a 16 m square of 0.5 m cells. */
	public static final int CELLS_PER_SIDE = 32;
	/** Cells of a UNIFORM or DENSE sector. */
	public static final int CELLS_PER_SECTOR = CELLS_PER_SIDE * CELLS_PER_SIDE;
	/** Edge links per direction. */
	static final int EDGE_LINKS_PER_DIRECTION = CELLS_PER_SIDE;
	/**
	 * Any two cells of the sector count as connected by a straight grid walk without stepping through it.
	 */
	public static final int RULE_OPEN = 1;
	/**
	 * The single height is compared with a query height in whole centimetres, not as {@code (int) (height * 100)}.
	 * The stored height is then exactly {@link #wholeCentimetres()} / 100f.
	 */
	public static final int RULE_WHOLE_CENTIMETRES = 2;
	public static final int ALL_RULES = RULE_OPEN | RULE_WHOLE_CENTIMETRES;

	public boolean isSparse() {
		return kind == SectorKind.SPARSE;
	}

	public boolean comparesWholeCentimetres() {
		return (rules & RULE_WHOLE_CENTIMETRES) != 0;
	}

	/** The height in whole centimetres of a sector with {@link #RULE_WHOLE_CENTIMETRES}. */
	public int wholeCentimetres() {
		if (!comparesWholeCentimetres()) throw new IllegalStateException("Sector has no whole-centimetre height");
		return Math.round(heights[0] * 100);
	}
}
