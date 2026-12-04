package com.aionemu.gameserver.geoEngine.navigation.model;

import java.util.List;

public final class NavigationModel {
	private final int tiles;
	private final RawSector[] sectors;
	private final int nodeCount;

	/**
	 * @param sectors sectors sorted by {@link NavigationModel#key}, with consecutive {@code firstNodeId} values
	 */
	public NavigationModel(int tiles, List<RawSector> sectors) {
		if (tiles < 1 || tiles > 1024) {
			throw new IllegalArgumentException("Invalid tile count: " + tiles);
		}
		this.tiles = tiles;
		this.sectors = sectors.toArray(new RawSector[0]);
		long total = 0;
		long previousKey = Long.MIN_VALUE;
		for (RawSector sector : this.sectors) {
			if (sector.tileX() < 0 || sector.tileY() < 0 || sector.tileX() >= tiles || sector.tileY() >= tiles) {
				throw new IllegalArgumentException("Sector outside map: " + sector.tileX() + "," + sector.tileY());
			}
			long key = NavigationModel.key(sector.tileX(), sector.tileY(), sector.layer());
			if (key <= previousKey) {
				throw new IllegalArgumentException("Sectors not sorted by key");
			}
			if (sector.firstNodeId() != total) {
				throw new IllegalArgumentException("Non-contiguous node ids");
			}
			if (sector.size() <= 0) {
				throw new IllegalArgumentException("Empty sector");
			}
			previousKey = key;
			total += sector.size();
		}
		if (total > Integer.MAX_VALUE) {
			throw new IllegalArgumentException("Too many nodes");
		}
		this.nodeCount = (int) total;
	}

	static long key(int tileX, int tileY, int layerId) {
		return (((long) tileY * 100000L + tileX) << 7) | layerId;
	}

	public int tiles() {
		return tiles;
	}

	public int nodeCount() {
		return nodeCount;
	}

	public RawSector[] sectors() {
		return sectors;
	}
}
