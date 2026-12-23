package com.aionemu.gameserver.geoEngine.models;

import java.util.Arrays;

public final class TerrainHeightmap {

	private static final int MAX_Z_EXCLUSIVE = 2048; // valid z values range from 0 (inclusive) to 2048 (exclusive)
	static final float Z_SCALE = MAX_Z_EXCLUSIVE / (0xFFFF + 1f);
	static final int CUTOUT_BIT = 1; // bit 0 marks a per-cell cutout (cell south-east of this corner); vertex heights are even
	private static final int HEIGHT_MASK = 0xFFFF & ~CUTOUT_BIT;

	private static final int TILE_SHIFT = 3; // 8x8 samples per storage tile
	private static final int TILE_SIZE = 1 << TILE_SHIFT;
	private static final int TILE_MASK = TILE_SIZE - 1;
	private static final int TILE_AREA = TILE_SIZE * TILE_SIZE;
	private static final int FLAT_FLAG = 0x80000000;
	private static final int U8_FLAG = 0x40000000;
	private static final int OFFSET_MASK = 0x3FFFFFFF;
	private static final int MAX_TILES = OFFSET_MASK / TILE_AREA;
	private static final int U8_MAX_HEIGHT_DELTA = 0xFE; // height deltas are even, leaving bit 0 for CUTOUT_BIT

	static final int COARSE_SHIFT = 4; // 16x16 cells (32x32 m) per coarse Z-bounds tile
	static final int COARSE_SIZE = 1 << COARSE_SHIFT;
	static final int COARSE_WORLD_SIZE = COARSE_SIZE * Terrain.HEIGHTMAP_UNIT_SIZE;
	private static final int TILE_TO_COARSE_SHIFT = COARSE_SHIFT - TILE_SHIFT;

	final int xSize, ySize;
	private final int tilesY;
	private final int coarseY;
	private final int[] tileMeta;
	private final short[] tileBase;
	private final byte[] u8Data;
	private final short[] u16Data;
	private final short flatValue;
	private final short[] coarseMin;
	private final short[] coarseMax;

	private TerrainHeightmap(int xSize, int ySize, int tilesY, int coarseY, int[] tileMeta, short[] tileBase, byte[] u8Data, short[] u16Data,
		short flatValue, short[] coarseMin, short[] coarseMax) {
		this.xSize = xSize;
		this.ySize = ySize;
		this.tilesY = tilesY;
		this.coarseY = coarseY;
		this.tileMeta = tileMeta;
		this.tileBase = tileBase;
		this.u8Data = u8Data;
		this.u16Data = u16Data;
		this.flatValue = flatValue;
		this.coarseMin = coarseMin;
		this.coarseMax = coarseMax;
	}

	public static TerrainHeightmap from(short[] data, int xSize, int ySize) {
		if (xSize < 0 || ySize < 0 || data.length != (long) xSize * ySize)
			throw new IllegalArgumentException("Expected terrain heightmap length " + ((long) xSize * ySize) + " but got " + data.length);
		if (xSize <= 1 || ySize <= 1)
			return new TerrainHeightmap(xSize, ySize, 0, 0, null, null, null, null, (short) 0, null, null);

		int tilesX = (xSize + TILE_SIZE - 1) >> TILE_SHIFT;
		int tilesY = (ySize + TILE_SIZE - 1) >> TILE_SHIFT;
		int tileCount = tilesX * tilesY;
		int[] tileMeta = new int[tileCount];
		short[] tileBase = new short[tileCount];
		int coarseX = (xSize + COARSE_SIZE - 1) >> COARSE_SHIFT;
		int coarseY = (ySize + COARSE_SIZE - 1) >> COARSE_SHIFT;
		short[] coarseMin = new short[coarseX * coarseY];
		short[] coarseMax = new short[coarseX * coarseY];
		boolean[] coarseHasSolid = new boolean[coarseX * coarseY];
		Arrays.fill(coarseMin, (short) -1);

		int u8TileCount = 0;
		int u16TileCount = 0;
		short firstInterior = data[ySize + 1];
		boolean allSameInterior = true;

		for (int tx = 0; tx < tilesX; tx++) {
			int x0 = Math.max(1, tx << TILE_SHIFT);
			int x1 = Math.min((tx + 1) << TILE_SHIFT, xSize);
			int coarseRow = (tx >> TILE_TO_COARSE_SHIFT) * coarseY;
			for (int ty = 0; ty < tilesY; ty++) {
				int y0 = Math.max(1, ty << TILE_SHIFT);
				int y1 = Math.min((ty + 1) << TILE_SHIFT, ySize);
				int tileIdx = tx * tilesY + ty;
				int min = 0x10000;
				int max = -1;
				boolean hasCutout = false;
				boolean allCutout = true;
				for (int x = x0; x < x1; x++) {
					int row = x * ySize;
					for (int y = y0; y < y1; y++) {
						int raw = Short.toUnsignedInt(data[row + y]);
						if ((raw & CUTOUT_BIT) != 0)
							hasCutout = true;
						else
							allCutout = false;
						int h = raw & HEIGHT_MASK;
						if (h < min)
							min = h;
						if (h > max)
							max = h;
					}
				}
				int cIdx = coarseRow + (ty >> TILE_TO_COARSE_SHIFT);
				if (!allCutout)
					coarseHasSolid[cIdx] = true;
				if (min < Short.toUnsignedInt(coarseMin[cIdx]))
					coarseMin[cIdx] = (short) min;
				if (max > Short.toUnsignedInt(coarseMax[cIdx]))
					coarseMax[cIdx] = (short) max;
				if (min == max && (!hasCutout || allCutout)) {
					int flatRaw = allCutout ? (min | CUTOUT_BIT) : min;
					tileMeta[tileIdx] = FLAT_FLAG | flatRaw;
					if (firstInterior != (short) flatRaw)
						allSameInterior = false;
				} else {
					allSameInterior = false;
					if (max - min <= U8_MAX_HEIGHT_DELTA) {
						tileMeta[tileIdx] = U8_FLAG | (u8TileCount * TILE_AREA);
						tileBase[tileIdx] = (short) min;
						u8TileCount++;
					} else {
						tileMeta[tileIdx] = u16TileCount * TILE_AREA;
						u16TileCount++;
					}
				}
			}
		}

		if (allSameInterior)
			return new TerrainHeightmap(xSize, ySize, 0, 0, null, null, null, null, firstInterior, null, null);
		if (u8TileCount > MAX_TILES || u16TileCount > MAX_TILES)
			throw new IllegalArgumentException("Terrain heightmap exceeds maximum tile capacity");

		byte[] u8Data = u8TileCount > 0 ? new byte[u8TileCount * TILE_AREA] : null;
		short[] u16Data = u16TileCount > 0 ? new short[u16TileCount * TILE_AREA] : null;

		for (int tx = 0; tx < tilesX; tx++) {
			int x0 = tx << TILE_SHIFT;
			int x1 = Math.min(x0 + TILE_SIZE, xSize);
			for (int ty = 0; ty < tilesY; ty++) {
				int tileIdx = tx * tilesY + ty;
				int meta = tileMeta[tileIdx];
				if (meta < 0)
					continue;
				int y0 = ty << TILE_SHIFT;
				int y1 = Math.min(y0 + TILE_SIZE, ySize);
				if ((meta & U8_FLAG) != 0) {
					int offset = meta & OFFSET_MASK;
					int min = Short.toUnsignedInt(tileBase[tileIdx]);
					for (int x = Math.max(1, x0); x < x1; x++) {
						int row = x * ySize;
						int localRow = offset + ((x - x0) << TILE_SHIFT);
						for (int y = Math.max(1, y0); y < y1; y++)
							u8Data[localRow + (y - y0)] = (byte) (Short.toUnsignedInt(data[row + y]) - min);
					}
				} else {
					for (int x = Math.max(1, x0); x < x1; x++) {
						int row = x * ySize;
						int localRow = meta + ((x - x0) << TILE_SHIFT);
						for (int y = Math.max(1, y0); y < y1; y++)
							u16Data[localRow + (y - y0)] = data[row + y];
					}
				}
			}
		}

		// Fold perimeter z=0 and the 1-vertex right/bottom cell overlap edges into each coarse tile's Z bounds
		for (int cx = 0; cx < coarseX; cx++) {
			int vx0 = cx << COARSE_SHIFT;
			int vxEdge = vx0 + COARSE_SIZE;
			int coarseRow = cx * coarseY;
			for (int cy = 0; cy < coarseY; cy++) {
				int vy0 = cy << COARSE_SHIFT;
				int vyEdge = vy0 + COARSE_SIZE;
				int idx = coarseRow + cy;
				if (cx == 0 || cy == 0)
					coarseHasSolid[idx] = true;
				if (!coarseHasSolid[idx]) {
					coarseMin[idx] = (short) -1;
					coarseMax[idx] = 0;
					continue;
				}
				int min = Short.toUnsignedInt(coarseMin[idx]);
				int max = Short.toUnsignedInt(coarseMax[idx]);
				if (cx == 0 || cy == 0 || vxEdge >= xSize || vyEdge >= ySize)
					min = 0;
				if (vxEdge < xSize) {
					int row = vxEdge * ySize;
					int vyEnd = Math.min(vyEdge, ySize - 1);
					for (int vy = Math.max(1, vy0); vy <= vyEnd; vy++) {
						int h = Short.toUnsignedInt(data[row + vy]) & HEIGHT_MASK;
						if (h < min)
							min = h;
						if (h > max)
							max = h;
					}
				}
				if (vyEdge < ySize) {
					int vxEnd = Math.min(vxEdge - 1, xSize - 1);
					for (int vx = Math.max(1, vx0); vx <= vxEnd; vx++) {
						int h = Short.toUnsignedInt(data[vx * ySize + vyEdge]) & HEIGHT_MASK;
						if (h < min)
							min = h;
						if (h > max)
							max = h;
					}
				}
				if (min <= max) {
					coarseMin[idx] = (short) min;
					coarseMax[idx] = (short) max;
				}
			}
		}

		return new TerrainHeightmap(xSize, ySize, tilesY, coarseY, tileMeta, u8TileCount > 0 ? tileBase : null, u8Data, u16Data, (short) 0, coarseMin, coarseMax);
	}

	boolean coarseOverlapsZ(int cx, int cy, float rayMinZ, float rayMaxZ) {
		if (tileMeta == null) {
			float flatZ = (Short.toUnsignedInt(flatValue) & HEIGHT_MASK) * Z_SCALE;
			if ((flatValue & CUTOUT_BIT) != 0)
				return (cx == 0 || cy == 0) && rayMaxZ >= 0f && rayMinZ <= flatZ;
			boolean onPerimeter = cx == 0 || cy == 0 || ((cx + 1) << COARSE_SHIFT) >= xSize || ((cy + 1) << COARSE_SHIFT) >= ySize;
			float minZ = onPerimeter ? 0f : flatZ;
			return rayMaxZ >= minZ && rayMinZ <= flatZ;
		}
		int idx = cx * coarseY + cy;
		int minRaw = Short.toUnsignedInt(coarseMin[idx]);
		int maxRaw = Short.toUnsignedInt(coarseMax[idx]);
		if (minRaw > maxRaw)
			return false;
		return rayMaxZ >= minRaw * Z_SCALE && rayMinZ <= maxRaw * Z_SCALE;
	}

	/**
	 * @return The constant Z if all 4 corners of cell {@code (xIndex, yIndex)} lie in the same interior flat tile,
	 *         {@link Float#NaN} if the cell is in an all-cutout tile, or {@link Float#NEGATIVE_INFINITY} otherwise.
	 */
	float getFlatCellZ(int xIndex, int yIndex) {
		if (xIndex >= 1 && yIndex >= 1 && xIndex < xSize - 1 && yIndex < ySize - 1) {
			if (tileMeta == null)
				return (flatValue & CUTOUT_BIT) != 0 ? Float.NaN : (Short.toUnsignedInt(flatValue) & HEIGHT_MASK) * Z_SCALE;
			if ((xIndex & TILE_MASK) != TILE_MASK && (yIndex & TILE_MASK) != TILE_MASK) {
				int meta = tileMeta[(xIndex >> TILE_SHIFT) * tilesY + (yIndex >> TILE_SHIFT)];
				if (meta < 0)
					return (meta & CUTOUT_BIT) != 0 ? Float.NaN : (meta & HEIGHT_MASK) * Z_SCALE;
			}
		}
		return Float.NEGATIVE_INFINITY;
	}

	/**
	 * @return True if cell {@code (xIndex, yIndex)} is outside the terrain bounds or marked as a cutout.
	 */
	boolean isCutoutOrOutOfBounds(int xIndex, int yIndex) {
		if (xIndex < 0 || yIndex < 0 || xIndex >= xSize || yIndex >= ySize)
			return true;
		if (xIndex == 0 || yIndex == 0)
			return false;
		if (tileMeta == null)
			return (flatValue & CUTOUT_BIT) != 0;
		int tileIdx = (xIndex >> TILE_SHIFT) * tilesY + (yIndex >> TILE_SHIFT);
		int meta = tileMeta[tileIdx];
		if (meta < 0)
			return (meta & CUTOUT_BIT) != 0;
		int localIdx = ((xIndex & TILE_MASK) << TILE_SHIFT) | (yIndex & TILE_MASK);
		if ((meta & U8_FLAG) != 0)
			return (u8Data[(meta & OFFSET_MASK) + localIdx] & CUTOUT_BIT) != 0;
		return (u16Data[meta + localIdx] & CUTOUT_BIT) != 0;
	}

	int getRaw(int xIndex, int yIndex) {
		if (tileMeta == null)
			return Short.toUnsignedInt(flatValue);
		int tileIdx = (xIndex >> TILE_SHIFT) * tilesY + (yIndex >> TILE_SHIFT);
		int meta = tileMeta[tileIdx];
		if (meta < 0)
			return meta & 0xFFFF;
		int localIdx = ((xIndex & TILE_MASK) << TILE_SHIFT) | (yIndex & TILE_MASK);
		if ((meta & U8_FLAG) != 0)
			return Short.toUnsignedInt(tileBase[tileIdx]) + (u8Data[(meta & OFFSET_MASK) + localIdx] & 0xFF);
		return Short.toUnsignedInt(u16Data[meta + localIdx]);
	}

	/**
	 * @param xIndex
	 *          int value of x / {@link Terrain#HEIGHTMAP_UNIT_SIZE}
	 * @param yIndex
	 *          int value of y / {@link Terrain#HEIGHTMAP_UNIT_SIZE}
	 * @return z value at the given position according to the game logic.<br>
	 *         The game renders n+1 terrain points on the x and y axis to make the max x and y coordinates inclusive instead of exclusive. These
	 *         additional points at (x=terrainXSize,y=*) and (x=*,y=terrainYSize) all have z=0.<br>
	 *         Additionally, any heightmap points at (x=0,y=*) and (x=*,y=0) are ignored and instead overwritten with z=0, so all points on the
	 *         perimeter of the rendered terrain always have z=0.
	 */
	float getZ(int xIndex, int yIndex) {
		if (xIndex < 0 || yIndex < 0 || xIndex > xSize || yIndex > ySize)
			return Float.NaN;
		if (xIndex == 0 || yIndex == 0 || xIndex == xSize || yIndex == ySize)
			return 0f;
		int raw;
		if (tileMeta == null) {
			raw = Short.toUnsignedInt(flatValue);
		} else {
			int tileIdx = (xIndex >> TILE_SHIFT) * tilesY + (yIndex >> TILE_SHIFT);
			int meta = tileMeta[tileIdx];
			if (meta < 0) {
				raw = meta;
			} else {
				int localIdx = ((xIndex & TILE_MASK) << TILE_SHIFT) | (yIndex & TILE_MASK);
				if ((meta & U8_FLAG) != 0)
					raw = Short.toUnsignedInt(tileBase[tileIdx]) + (u8Data[(meta & OFFSET_MASK) + localIdx] & 0xFF);
				else
					raw = Short.toUnsignedInt(u16Data[meta + localIdx]);
			}
		}
		return (raw & HEIGHT_MASK) * Z_SCALE;
	}
}
