package com.aionemu.gameserver.geoEngine.navigation.model;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.*;

import com.aionemu.gameserver.geoEngine.navigation.LoadedNavigation;
import com.aionemu.gameserver.geoEngine.scene.DespawnableNode.DespawnableType;


public final class NavigationCodec {
	static final byte[] MAGIC = {'B', 'A', 'N', 'V'};
	/**
	 * Version of the NAV container; 2 added {@link RawSector#rules()}.
	 */
	public static final int CONTAINER_VERSION = 2;
	private static final int CELLS_PER_SIDE = RawSector.CELLS_PER_SIDE;
	private static final int CELLS_PER_SECTOR = RawSector.CELLS_PER_SECTOR;
	private static final int EDGE_LINKS = 4 * CELLS_PER_SIDE;
	private static final int MAX_LAYER = 127;
	private static final byte EXACT = (byte) NodeType.EXACT.ordinal();
	private static final byte BLOCKED = (byte) NodeType.BLOCKED.ordinal();
	private static final byte TERRAIN = (byte) NodeType.TERRAIN.ordinal();

	private NavigationCodec() {
	}

	/**
	 * Cell index of edge link {@code idx} (direction d at {@code d * 32 + n}, n the cell's coordinate along that edge).
	 */
	private static int edgeCell(int idx) {
		int d = idx / CELLS_PER_SIDE, n = idx % CELLS_PER_SIDE;
		return switch (d) {
			case 0 -> n * CELLS_PER_SIDE + CELLS_PER_SIDE - 1;
			case 1 -> (CELLS_PER_SIDE - 1) * CELLS_PER_SIDE + n;
			case 2 -> n * CELLS_PER_SIDE;
			default -> n;
		};
	}

	private static int u8(ByteBuffer in) throws IOException {
		if (!in.hasRemaining()) {
			throw new IOException("Truncated navigation data");
		}
		return in.get() & 0xFF;
	}

	private static long varint(ByteBuffer in) throws IOException {
		long value = 0;
		for (int shift = 0; shift < 64; shift += 7) {
			int b = u8(in);
			value |= (long) (b & 0x7F) << shift;
			if ((b & 0x80) == 0) {
				return value;
			}
		}
		throw new IOException("Varint too long");
	}

	/**
	 * Zigzag-coded signed varint.
	 */
	private static long signed(ByteBuffer in) throws IOException {
		long raw = varint(in);
		return (raw >>> 1) ^ -(raw & 1);
	}

	/**
	 * Unsigned varint that must fit into an int.
	 */
	private static int intVarint(ByteBuffer in) throws IOException {
		long value = varint(in);
		if (value < 0 || value > Integer.MAX_VALUE) {
			throw new IOException("Value out of range " + value);
		}
		return (int) value;
	}

	/**
	 * Zigzag-coded signed varint that must fit into an int.
	 */
	private static int intSigned(ByteBuffer in) throws IOException {
		long value = signed(in);
		if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
			throw new IOException("Value out of range " + value);
		}
		return (int) value;
	}

	/**
	 * A link target, which must name a node of the map.
	 */
	private static int linkTarget(long target, long nodeCount) throws IOException {
		if (target < 0 || target >= nodeCount) {
			throw new IOException("Link target out of range " + target);
		}
		return (int) target;
	}

	private static int int32(ByteBuffer in) throws IOException {
		if (in.remaining() < Integer.BYTES) {
			throw new IOException("Truncated navigation data");
		}
		return in.getInt();
	}

	private static short int16(ByteBuffer in) throws IOException {
		if (in.remaining() < Short.BYTES) {
			throw new IOException("Truncated navigation data");
		}
		return in.getShort();
	}

	private static long int64(ByteBuffer in) throws IOException {
		if (in.remaining() < Long.BYTES) {
			throw new IOException("Truncated navigation data");
		}
		return in.getLong();
	}

	private static byte[] bytes(ByteBuffer in, int count) throws IOException {
		if (count < 0 || count > in.remaining()) {
			throw new IOException("Truncated navigation data");
		}
		byte[] value = new byte[count];
		in.get(value);
		return value;
	}

	private static float[] readHeights(ByteBuffer in, byte[] kinds) throws IOException {
		float[] heights = new float[kinds.length];
		long base = signed(in);
		for (int k = 0; k < kinds.length; k++) {
			if (kinds[k] != EXACT) {
				heights[k] = Float.NaN;
				continue;
			}
			long cm = base + signed(in);
			if (cm < Integer.MIN_VALUE || cm > Integer.MAX_VALUE) {
				throw new IOException("Height out of range");
			}
			heights[k] = ((int) cm) / 100f;
		}
		long count = varint(in);
		int k = 0;
		for (long e = 0; e < count; e++) {
			k += intVarint(in);
			if (k < 0 || k >= kinds.length || kinds[k] != EXACT) {
				throw new IOException("Invalid height exception");
			}
			heights[k] = Float.intBitsToFloat(int32(in));
		}
		return heights;
	}

	private static NavigationModel decodePayload(ByteBuffer in, int tiles) throws IOException {
		int payloadLength = in.remaining();
		long sectorCount = varint(in);
		long nodeCount = varint(in);
		if (nodeCount < 0 || nodeCount > Integer.MAX_VALUE) {
			throw new IOException("Invalid node count " + nodeCount);
		}
		if (sectorCount < 0 || sectorCount > payloadLength) {
			throw new IOException("Invalid sector count " + sectorCount);
		}
		List<RawSector> sectors = new ArrayList<>((int) sectorCount);
		long first = 0;
		for (int s = 0; s < sectorCount; s++) {
			int tileX = intVarint(in), tileY = intVarint(in);
			int layer = u8(in);
			int kindOrdinal = u8(in);
			if (layer > MAX_LAYER || kindOrdinal >= SectorKind.values().length) {
				throw new IOException("Invalid sector header");
			}
			if (tileX < 0 || tileY < 0 || tileX >= tiles || tileY >= tiles) {
				throw new IOException("Sector outside map");
			}
			SectorKind kind = SectorKind.values()[kindOrdinal];
			if (kind == SectorKind.SPARSE) {
				int size = intVarint(in);
				// Each record takes at least four bytes.
				if (size <= 0 || size > in.remaining() / 4) {
					throw new IOException("Invalid record count " + size);
				}
				int[] rx = new int[size], ry = new int[size], rz = new int[size];
				int[] links = new int[size * 4];
				for (int j = 0; j < size; j++) {
					rx[j] = intVarint(in);
					ry[j] = intVarint(in);
					rz[j] = intSigned(in);
					if (rx[j] / CELLS_PER_SIDE != tileX || ry[j] / CELLS_PER_SIDE != tileY) {
						throw new IOException("Record outside sector");
					}
					if (j > 0 && compareRecords(rx, ry, rz, j - 1, j) > 0) {
						throw new IOException("Unsorted records");
					}
					int mask = u8(in);
					for (int d = 0; d < 4; d++) {
						links[j * 4 + d] = (mask & (1 << d)) == 0 ? -1 : linkTarget(first + j + signed(in), nodeCount);
					}
				}
				sectors.add(new RawSector(tileX, tileY, layer, kind, 0, (int) first, size, null, null, null, links, rx, ry, rz));
				first += size;
				continue;
			}
			int rules = u8(in);
			byte[] kinds = bytes(in, kind == SectorKind.UNIFORM ? 1 : CELLS_PER_SECTOR);
			for (byte cellKind : kinds) {
				if (cellKind < EXACT || cellKind > BLOCKED) {
					throw new IOException("Invalid cell kind " + cellKind);
				}
			}
			float[] heights = readHeights(in, kinds);
			byte[] intra = new byte[CELLS_PER_SECTOR];
			for (int c = 0; c < CELLS_PER_SECTOR; c += 2) {
				int packed = u8(in);
				intra[c] = (byte) (packed & 15);
				intra[c + 1] = (byte) (packed >> 4);
			}
			byte[] presence = bytes(in, EDGE_LINKS / 8);
			int[] links = new int[EDGE_LINKS];
			for (int idx = 0; idx < EDGE_LINKS; idx++) {
				links[idx] = (presence[idx >> 3] & (1 << (idx & 7))) == 0 ? -1 : 0;
			}
			for (int idx = 0; idx < EDGE_LINKS; idx++) {
				if (links[idx] == -1) {
					continue;
				}
				links[idx] = linkTarget(first + edgeCell(idx) + signed(in), nodeCount);
			}
			var sector = new RawSector(tileX, tileY, layer, kind, rules, (int) first, CELLS_PER_SECTOR, kinds, heights, intra, links, null, null, null);
			checkRules(sector);
			sectors.add(sector);
			first += CELLS_PER_SECTOR;
		}
		if (in.remaining() != 0) {
			throw new IOException("Unconsumed navigation bytes: " + in.remaining());
		}
		if (first != nodeCount) {
			throw new IOException("Node count mismatch");
		}
		return new NavigationModel(tiles, sectors);
	}

	/**
	 * Rejects unknown rule bits and a whole-centimetre rule on anything but one exact height of whole centimetres.
	 */
	private static void checkRules(RawSector sector) throws IOException {
		if ((sector.rules() & ~RawSector.ALL_RULES) != 0) {
			throw new IOException("Unknown sector rules " + sector.rules());
		}
		if (!sector.comparesWholeCentimetres()) {
			return;
		}
		if (sector.kind() != SectorKind.UNIFORM || sector.cellKinds()[0] != EXACT
				|| Float.floatToIntBits(sector.wholeCentimetres() / 100f) != Float.floatToIntBits(sector.heights()[0])) {
			throw new IOException("Whole-centimetre sector without one exact centimetre height at " + sector.tileX() + "," + sector.tileY());
		}
	}

	private static int compareRecords(int[] rx, int[] ry, int[] rz, int a, int b) {
		int comparison = Integer.compare(rx[a], rx[b]);
		if (comparison == 0) {
			comparison = Integer.compare(ry[a], ry[b]);
		}
		return comparison == 0 ? Integer.compare(rz[a], rz[b]) : comparison;
	}

	/**
	 * Parses NAV v2 container bytes, decodes the navigation payload and builds the graph of the map.
	 *
	 * @return the graph and the baked blocked-node keys of the container
	 * @throws IOException if the bytes are not a valid NAV v2 container
	 */
	public static LoadedNavigation decode(byte[] bytes, TerrainHeightResolver terrain) throws IOException {
		var in = ByteBuffer.wrap(bytes);
		if (!Arrays.equals(bytes(in, MAGIC.length), MAGIC)) {
			throw new IOException("Not a NAV v2 container");
		}
		int version = int32(in);
		if (version != CONTAINER_VERSION) {
			throw new IOException("Unsupported NAV container version " + version);
		}
		int tiles = int32(in);
		int64(in); // The fingerprint is read to step over its eight bytes; the server does not use it.
		int navigationLength = int32(in);
		if (navigationLength < 0 || navigationLength > in.remaining()) {
			throw new IOException("Invalid navigation length " + navigationLength);
		}
		int payloadStart = in.position();
		ByteBuffer payload = in.slice(payloadStart, navigationLength);
		in.position(payloadStart + navigationLength);
		int entries = int32(in);
		if (entries < 0 || entries > in.remaining()) {
			throw new IOException("Invalid blocked entry count " + entries);
		}
		Map<String, int[]> blocked = new HashMap<>();
		for (int e = 0; e < entries; e++) {
			byte type = (byte) u8(in);
			try {
				DespawnableType.getById(type);
			} catch (IllegalArgumentException invalidType) {
				throw new IOException("Invalid blocked-node type " + (type & 0xFF), invalidType);
			}
			short id = int16(in);
			int count = intVarint(in);
			if (count < 0 || count > in.remaining()) {
				throw new IOException("Invalid blocked-node count " + count);
			}
			int[] ids = new int[count];
			long value = 0;
			for (int i = 0; i < count; i++) {
				value = i == 0 ? varint(in) : value + varint(in);
				if (value > Integer.MAX_VALUE) {
					throw new IOException("Blocked node id out of range");
				}
				ids[i] = (int) value;
			}
			if (blocked.put(type + ":" + id, ids) != null) {
				throw new IOException("Duplicate blocked-node key " + type + ":" + id);
			}
		}
		if (in.remaining() != 0) {
			throw new IOException("Unconsumed container bytes: " + in.remaining());
		}
		NavigationModel model = decodePayload(payload, tiles);
		return new LoadedNavigation(Graph.build(model, terrain), blocked);
	}
}
