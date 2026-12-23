package com.aionemu.gameserver.geoEngine.models;

import java.util.BitSet;
import java.util.stream.IntStream;

public final class TerrainMaterials {

	private static final int TILE_SHIFT = 4; // 16x16 samples per storage tile
	private static final int TILE_SIZE = 1 << TILE_SHIFT;
	private static final int TILE_MASK = TILE_SIZE - 1;
	private static final int TILE_AREA = TILE_SIZE * TILE_SIZE;
	private static final int FLAT_FLAG = 0x80000000;

	final int xSize, ySize;
	private final int tilesY;
	private final int[] tileOffsets;
	private final byte[] data;
	private final byte flatValue;
	private final BitSet materialIds = new BitSet(256);

	private TerrainMaterials(int xSize, int ySize, int tilesY, int[] tileOffsets, byte[] data, byte flatValue) {
		this.xSize = xSize;
		this.ySize = ySize;
		this.tilesY = tilesY;
		this.tileOffsets = tileOffsets;
		this.data = data;
		this.flatValue = flatValue;
		if (tileOffsets == null) {
			materialIds.set(Byte.toUnsignedInt(flatValue));
		} else {
			for (int meta : tileOffsets) {
				if (meta < 0)
					materialIds.set(Byte.toUnsignedInt((byte) meta));
			}
			for (byte b : data)
				materialIds.set(Byte.toUnsignedInt(b));
		}
		materialIds.clear(0);
	}

	IntStream materialIds() {
		return materialIds.stream();
	}

	public static TerrainMaterials from(byte[] raw, int xSize, int ySize) {
		if (xSize < 0 || ySize < 0 || raw.length != (long) xSize * ySize)
			throw new IllegalArgumentException("Expected terrain materials length " + ((long) xSize * ySize) + " but got " + raw.length);
		if (raw.length == 0)
			return new TerrainMaterials(xSize, ySize, 0, null, null, (byte) 0);

		int tilesX = (xSize + TILE_SIZE - 1) >> TILE_SHIFT;
		int tilesY = (ySize + TILE_SIZE - 1) >> TILE_SHIFT;
		int[] tileOffsets = new int[tilesX * tilesY];
		int nonFlatCount = 0;
		byte first = raw[0];
		boolean allSame = true;

		for (int tx = 0; tx < tilesX; tx++) {
			int x0 = tx << TILE_SHIFT;
			int x1 = Math.min(x0 + TILE_SIZE, xSize);
			for (int ty = 0; ty < tilesY; ty++) {
				int y0 = ty << TILE_SHIFT;
				int y1 = Math.min(y0 + TILE_SIZE, ySize);
				byte tileFirst = raw[x0 * ySize + y0];
				boolean same = true;
				outer:
				for (int x = x0; x < x1; x++) {
					int row = x * ySize;
					for (int y = y0; y < y1; y++) {
						if (raw[row + y] != tileFirst) {
							same = false;
							break outer;
						}
					}
				}
				int tileIdx = tx * tilesY + ty;
				if (same) {
					tileOffsets[tileIdx] = FLAT_FLAG | (tileFirst & 0xFF);
					if (tileFirst != first)
						allSame = false;
				} else {
					allSame = false;
					tileOffsets[tileIdx] = nonFlatCount * TILE_AREA;
					nonFlatCount++;
				}
			}
		}

		if (allSame)
			return new TerrainMaterials(xSize, ySize, 0, null, null, first);

		byte[] data = new byte[nonFlatCount * TILE_AREA];
		for (int tx = 0; tx < tilesX; tx++) {
			int x0 = tx << TILE_SHIFT;
			int x1 = Math.min(x0 + TILE_SIZE, xSize);
			for (int ty = 0; ty < tilesY; ty++) {
				int meta = tileOffsets[tx * tilesY + ty];
				if (meta < 0)
					continue;
				int y0 = ty << TILE_SHIFT;
				int y1 = Math.min(y0 + TILE_SIZE, ySize);
				for (int x = x0; x < x1; x++) {
					int row = x * ySize;
					System.arraycopy(raw, row + y0, data, meta + ((x - x0) << TILE_SHIFT), y1 - y0);
				}
			}
		}
		return new TerrainMaterials(xSize, ySize, tilesY, tileOffsets, data, (byte) 0);
	}

	int getMaterialAt(float x, float y) {
		if (!(x >= 0f && y >= 0f))
			return 0;
		int xIndex = (int) Math.floor(x / Terrain.HEIGHTMAP_UNIT_SIZE);
		int yIndex = (int) Math.floor(y / Terrain.HEIGHTMAP_UNIT_SIZE);
		if (xIndex >= xSize || yIndex >= ySize)
			return 0;
		if (tileOffsets == null)
			return Byte.toUnsignedInt(flatValue);
		return Byte.toUnsignedInt(getRaw(xIndex, yIndex));
	}

	private byte getRaw(int xIndex, int yIndex) {
		int meta = tileOffsets[(xIndex >> TILE_SHIFT) * tilesY + (yIndex >> TILE_SHIFT)];
		if (meta < 0)
			return (byte) meta;
		return data[meta + (((xIndex & TILE_MASK) << TILE_SHIFT) | (yIndex & TILE_MASK))];
	}
}
