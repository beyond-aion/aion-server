package com.aionemu.gameserver.geoEngine.navigation.model;

import java.nio.ByteBuffer;
import java.util.*;

import com.aionemu.gameserver.utils.PositionUtil;

/**
 * The navigation graph of one map, as the search reads it. It owns all resident sectors of the map and resolves node IDs, positions
 * and links. Heights are resolved once,
 * when the map is built, so TERRAIN cells come from the terrain resolver given at that time.
 *
 * <p>The model's links (node ids, see {@link RawSector}) are kept in a compact resident form that resolves to exactly the
 * same targets:
 * <ul>
 *   <li>Intra-sector link masks of UNIFORM and DENSE sectors are dropped when they never cut a link between two finite
 *       cells (a link to or from a non-finite cell resolves to no neighbour anyway).</li>
 *   <li>An edge link into a UNIFORM or DENSE sector always lands on the facing cell, so only the target layer is kept
 *       (one byte per edge cell, identical edges shared within the map); other edge links are listed explicitly.</li>
 *   <li>SPARSE records keep their cell inside the sector (one char), their height and a 16-bit delta per link to the
 *       record's own node id; the few links further away are listed explicitly.</li>
 * </ul>
 */
public final class Graph {

	/**
	 * Cell offsets of the four cardinal directions: 0 is +X, 1 is +Y, 2 is -X, 3 is -Y.
	 */
	private static final int[] DX = {1, 0, -1, 0}, DY = {0, 1, 0, -1};

	// The asset stores each 16 m sector as a 32x32 grid of 0.5 m cells.
	private static final int CELLS_PER_SIDE = RawSector.CELLS_PER_SIDE;
	private static final int CELLS_PER_SECTOR = RawSector.CELLS_PER_SECTOR;
	private static final int EDGE_LINKS = 4 * CELLS_PER_SIDE;
	private static final float SECTOR_SIZE_METRES = 16f;
	private static final float CELL_SIZE_METRES = 0.5f;
	private static final float CELL_CENTRE_OFFSET_METRES = CELL_SIZE_METRES / 2;
	private static final int CENTIMETRES_PER_METRE = 100;
	private static final float METRES_PER_CENTIMETRE = 0.01f;
	// The original data links ledges many metres apart (map 301130000 has a 10.4 m one-way drop). This deliberately deviates from the
	// original server: a link whose height changes by more than this is cut, so NPCs do not walk off platforms or through the air.
	private static final float MAX_LINK_STEP_METRES = 2f;
	// Node lookup accepts a difference of at most 69 integer centimetres.
	private static final int MAX_HEIGHT_DIFFERENCE_CM = 69;
	// RawSector keys keep the layer in their seven low bits.
	private static final int LAYER_KEY_BITS = 7;
	private static final int MAX_DIAGNOSTIC_LAYERS = 8;
	private static final int MAX_DIAGNOSTIC_RECORDS = 4;
	// Edge-layer markers (any other value is the target layer).
	private static final byte NO_EDGE_LINK = -1, EXPLICIT_EDGE_LINK = -2;
	// Sparse link markers (any other value is the delta to the record's own node id).
	private static final short NO_LINK = Short.MIN_VALUE, FAR_LINK = Short.MIN_VALUE + 1;
	// Shared by the many sectors without explicit or far links.
	private static final byte[] NO_BYTES = new byte[0];
	private static final int[] NO_INTS = new int[0];

	private final Sector[] sectors;
	private final long[] sectorKeys;
	private final int[] sectorFirstNodeIds;
	private final int nodeCount, tiles;

	/**
	 * Builds the graph of a map. Heights are resolved here, so TERRAIN cells come from the given terrain resolver.
	 */
	public static Graph build(NavigationModel model, TerrainHeightResolver terrain) {
		return new Graph(model, terrain);
	}

	private Graph(NavigationModel model, TerrainHeightResolver terrain) {
		tiles = model.tiles();
		nodeCount = model.nodeCount();
		RawSector[] source = model.sectors();
		sectors = new Sector[source.length];
		sectorKeys = new long[source.length];
		sectorFirstNodeIds = new int[source.length];
		for (int i = 0; i < source.length; i++) {
			sectorKeys[i] = NavigationModel.key(source[i].tileX(), source[i].tileY(), source[i].layer());
			sectorFirstNodeIds[i] = source[i].firstNodeId();
		}
		Map<ByteBuffer, byte[]> sharedEdgeLayers = new HashMap<>();
		// One scratch buffer for all sectors of this build: only the copy that is kept per sector is a new array
		float[] terrainScratch = new float[CELLS_PER_SECTOR];
		for (int i = 0; i < source.length; i++) {
			Sector sector = source[i].isSparse() ? sparse(source[i]) : dense(source, source[i], terrain, terrainScratch);
			if (!sector.isSparse()) {
				byte[][] edgeLayers = sector.edgeLayers();
				for (int d = 0; d < 4; d++) {
					byte[] own = edgeLayers[d];
					edgeLayers[d] = sharedEdgeLayers.computeIfAbsent(ByteBuffer.wrap(own), key -> own);
				}
			}
			sectors[i] = sector;
		}
	}

	private static Sector sparse(RawSector sector) {
		int size = sector.size();
		char[] cells = new char[size];
		short[] links = new short[size * 4];
		List<Integer> farSlots = new ArrayList<>(), farTargets = new ArrayList<>();
		for (int j = 0; j < size; j++) {
			cells[j] = (char) ((sector.recordX()[j] - sector.tileX() * CELLS_PER_SIDE)
					| (sector.recordY()[j] - sector.tileY() * CELLS_PER_SIDE) << Sector.CELL_Y_SHIFT);
			for (int d = 0; d < 4; d++) {
				int slot = j * 4 + d, target = sector.links()[slot];
				long delta = (long) target - (sector.firstNodeId() + j);
				if (target < 0) {
					links[slot] = NO_LINK;
				} else if (delta > FAR_LINK && delta <= Short.MAX_VALUE) {
					links[slot] = (short) delta;
				} else {
					links[slot] = FAR_LINK;
					farSlots.add(slot);
					farTargets.add(target);
				}
			}
		}
		return new Sector(sector.tileX(), sector.tileY(), sector.layer(), sector.kind(), 0, sector.firstNodeId(), null, null, null, null,
				null, cells, sector.recordZ(), links, toArray(farSlots), toArray(farTargets));
	}

	private static Sector dense(RawSector[] source, RawSector sector, TerrainHeightResolver terrain, float[] terrainScratch) {
		float[] heights = resolveTerrain(sector, terrain, terrainScratch);
		byte[] intraLinks = cutsLinks(sector.intraLinks(), heights) ? sector.intraLinks() : null;
		byte[][] edgeLayers = new byte[4][CELLS_PER_SIDE];
		List<Integer> explicitIndices = new ArrayList<>(), explicitTargets = new ArrayList<>();
		for (int idx = 0; idx < EDGE_LINKS; idx++) {
			int target = sector.links()[idx];
			int direction = idx / CELLS_PER_SIDE, n = idx % CELLS_PER_SIDE;
			if (target < 0) {
				edgeLayers[direction][n] = NO_EDGE_LINK;
				continue;
			}
			RawSector destination = source[sectorIndex(source, target)];
			int x = direction == 0 ? CELLS_PER_SIDE - 1 : direction == 2 ? 0 : n;
			int y = direction == 1 ? CELLS_PER_SIDE - 1 : direction == 3 ? 0 : n;
			int neighbourCellX = sector.tileX() * CELLS_PER_SIDE + x + DX[direction];
			int neighbourCellY = sector.tileY() * CELLS_PER_SIDE + y + DY[direction];
			if (neighbourCellX >= 0 && neighbourCellY >= 0 && !destination.isSparse()
					&& destination.tileX() == neighbourCellX / CELLS_PER_SIDE && destination.tileY() == neighbourCellY / CELLS_PER_SIDE
					&& target == destination.firstNodeId() + (neighbourCellY % CELLS_PER_SIDE) * CELLS_PER_SIDE + neighbourCellX % CELLS_PER_SIDE) {
				edgeLayers[direction][n] = (byte) destination.layer();
			} else {
				edgeLayers[direction][n] = EXPLICIT_EDGE_LINK;
				explicitIndices.add(idx);
				explicitTargets.add(target);
			}
		}
		byte[] indices = explicitIndices.isEmpty() ? NO_BYTES : new byte[explicitIndices.size()];
		for (int k = 0; k < indices.length; k++) {
			indices[k] = (byte) (int) explicitIndices.get(k);
		}
		return new Sector(sector.tileX(), sector.tileY(), sector.layer(), sector.kind(), sector.rules(), sector.firstNodeId(), heights, intraLinks,
				edgeLayers, indices, toArray(explicitTargets), null, null, null, null, null);
	}

	/**
	 * Replaces the stored BLOCKED/TERRAIN markers of a dense or uniform sector with the heights they stand for. A sector
	 * whose resolved cells all agree keeps a single height. The cells are first written into the given scratch buffer; only a
	 * sector that keeps its per-cell heights gets its own copy.
	 */
	private static float[] resolveTerrain(RawSector sector, TerrainHeightResolver terrain, float[] resolved) {
		float[] stored = sector.heights();
		byte[] kinds = sector.cellKinds();
		if (stored.length == 1 && kinds[0] != NodeType.TERRAIN.ordinal()) {
			return stored;
		}
		for (int c = 0; c < CELLS_PER_SECTOR; c++) {
			int kind = kinds.length == 1 ? kinds[0] : kinds[c];
			float h = stored.length == 1 ? stored[0] : stored[c];
			if (kind == NodeType.TERRAIN.ordinal()) {
				resolved[c] = terrain == null
						? Float.NaN
						: terrain.heightAt(
						sector.tileX() * SECTOR_SIZE_METRES + (c % CELLS_PER_SIDE) * CELL_SIZE_METRES + CELL_CENTRE_OFFSET_METRES,
						sector.tileY() * SECTOR_SIZE_METRES + (c / CELLS_PER_SIDE) * CELL_SIZE_METRES + CELL_CENTRE_OFFSET_METRES);
			} else {
				resolved[c] = kind == NodeType.BLOCKED.ordinal() ? Float.NaN : h;
			}
		}
		for (int c = 1; c < CELLS_PER_SECTOR; c++) {
			if (Float.floatToIntBits(resolved[c]) != Float.floatToIntBits(resolved[0])) {
				return Arrays.copyOf(resolved, CELLS_PER_SECTOR);
			}
		}
		return new float[]{resolved[0]};
	}

	/**
	 * Whether the mask cuts an intra-sector link between two finite cells (only then does it change a neighbour).
	 */
	private static boolean cutsLinks(byte[] intraLinks, float[] heights) {
		for (int c = 0; c < CELLS_PER_SECTOR; c++) {
			if (!Float.isFinite(heights[heights.length == 1 ? 0 : c])) {
				continue;
			}
			int x = c % CELLS_PER_SIDE, y = c / CELLS_PER_SIDE;
			for (int d = 0; d < 4; d++) {
				int nx = x + DX[d], ny = y + DY[d];
				if (nx < 0 || ny < 0 || nx >= CELLS_PER_SIDE || ny >= CELLS_PER_SIDE || (intraLinks[c] & (1 << d)) != 0) {
					continue;
				}
				if (Float.isFinite(heights[heights.length == 1 ? 0 : ny * CELLS_PER_SIDE + nx])) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * The stored height of a cell in whole centimetres, as the lookup compares it: rounded for a sector with
	 * {@link RawSector#RULE_WHOLE_CENTIMETRES}, whose height is exactly a whole number of centimetres, else truncated.
	 */
	private static int storedCentimetres(Sector sector, float height) {
		return (sector.rules() & RawSector.RULE_WHOLE_CENTIMETRES) != 0
				? Math.round(height * CENTIMETRES_PER_METRE)
				: (int) (height * CENTIMETRES_PER_METRE);
	}

	private static int sectorIndex(RawSector[] source, int node) {
		int low = 0, high = source.length - 1;
		while (low < high) {
			int middle = (low + high + 1) >>> 1;
			if (source[middle].firstNodeId() <= node) {
				low = middle;
			} else {
				high = middle - 1;
			}
		}
		return low;
	}

	private static int[] toArray(List<Integer> values) {
		return values.isEmpty() ? NO_INTS : values.stream().mapToInt(Integer::intValue).toArray();
	}

	/**
	 * Identity of the sector of a node: tile x, tile y and layer, packed like {@link NavigationModel#key}.
	 */
	public long sectorOf(int node) {
		Sector sector = sectors[sectorIndex(node)];
		return NavigationModel.key(sector.tileX(), sector.tileY(), sector.layer());
	}

	/**
	 * Whether the sector of a node has the open rule, so that any two of its cells count as connected (see {@link RawSector#RULE_OPEN}).
	 */
	public boolean isOpenSector(int node) {
		return (sectors[sectorIndex(node)].rules() & RawSector.RULE_OPEN) != 0;
	}

	private int sectorIndex(int node) {
		Objects.checkIndex(node, nodeCount);
		int i = Arrays.binarySearch(sectorFirstNodeIds, node);
		if (i < 0) {
			i = -i - 2;
		}
		return i;
	}

	private int sectorIndex(int tileX, int tileY, int layer) {
		return Arrays.binarySearch(sectorKeys, NavigationModel.key(tileX, tileY, layer));
	}

	private float height(int sectorIndex, int local) {
		Sector sector = sectors[sectorIndex];
		if (sector.isSparse()) {
			return sector.recordZ()[local] * METRES_PER_CENTIMETRE;
		}
		float[] heights = sector.heights();
		return heights[heights.length == 1 ? 0 : local];
	}

	private float positionX(int sectorIndex, int local) {
		Sector sector = sectors[sectorIndex];
		return sector.isSparse()
				? sector.cellX(local) * CELL_SIZE_METRES + CELL_CENTRE_OFFSET_METRES
				: sector.tileX() * SECTOR_SIZE_METRES + (local % CELLS_PER_SIDE) * CELL_SIZE_METRES + CELL_CENTRE_OFFSET_METRES;
	}

	private float positionY(int sectorIndex, int local) {
		Sector sector = sectors[sectorIndex];
		return sector.isSparse()
				? sector.cellY(local) * CELL_SIZE_METRES + CELL_CENTRE_OFFSET_METRES
				: sector.tileY() * SECTOR_SIZE_METRES + (local / CELLS_PER_SIDE) * CELL_SIZE_METRES + CELL_CENTRE_OFFSET_METRES;
	}

	/**
	 * Writes the centre of the node into {@code position} as {x, y, z}.
	 */
	public void writePosition(int node, float[] position) {
		int i = sectorIndex(node);
		int local = node - sectorFirstNodeIds[i];
		position[0] = positionX(i, local);
		position[1] = positionY(i, local);
		position[2] = height(i, local);
	}

	/**
	 * Maps a world point to its graph node: the node of the cell and layer at the point, or -1. Half-metre
	 * indices are truncated, not rounded, and wrapped to 16 bits {@code (short)(int)(x * 2)}.
	 * A point of -0.5 m to 0 m therefore maps to cell 0.
	 */
	public int nodeAt(float[] point) {
		if (!PositionUtil.isFinite(point)) {
			return -1;
		}
		short cellX = (short) (int) (point[0] * 2), cellY = (short) (int) (point[1] * 2);
		// The lookup checks the range itself; cellX * 0.5 is exact, so the lookup reads exactly the cell cellX.
		return findNode(cellX * 0.5f, cellY * 0.5f, point[2]);
	}

	/**
	 * Exact XY cell lookup with the centimetre-height tolerance, not a nearest-node search. It resolves the cell and layer
	 * without snapping to a different nearby floor.
	 */
	public int findNodeAtPosition(float[] point) {
		return findNode(point[0], point[1], point[2]);
	}

	private int findNode(float x, float y, float height) {
		if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(height)) {
			return -1;
		}
		if (x < 0 || y < 0 || x >= tiles * SECTOR_SIZE_METRES || y >= tiles * SECTOR_SIZE_METRES) {
			return -1;
		}
		int cellX = (int) (x / CELL_SIZE_METRES), cellY = (int) (y / CELL_SIZE_METRES);
		int z = (int) (height * CENTIMETRES_PER_METRE);
		long key = NavigationModel.key(cellX / CELLS_PER_SIDE, cellY / CELLS_PER_SIDE, 0);
		int i = Arrays.binarySearch(sectorKeys, key);
		if (i < 0) {
			i = -i - 1;
		}
		for (; i < sectorKeys.length && (sectorKeys[i] >>> LAYER_KEY_BITS) == (key >>> LAYER_KEY_BITS); i++) {
			var sector = sectors[i];
			if (sector.isSparse()) {
				int[] rz = sector.recordZ();
				// Heights within the inclusive centimetre tolerance count as equal.
				int lowerBound = 0, upperBound = rz.length;
				while (lowerBound < upperBound) {
					int middleIndex = (lowerBound + upperBound) >>> 1;
					int comparison = Integer.compare(cellX, sector.cellX(middleIndex));
					if (comparison == 0) {
						comparison = Integer.compare(cellY, sector.cellY(middleIndex));
					}
					if (comparison == 0) {
						long delta = (long) z - rz[middleIndex];
						comparison = Math.abs(delta) <= MAX_HEIGHT_DIFFERENCE_CM ? 0 : Long.signum(delta);
					}
					if (comparison == 0) {
						return sector.firstNodeId() + middleIndex;
					}
					if (comparison < 0) {
						upperBound = middleIndex;
					} else {
						lowerBound = middleIndex + 1;
					}
				}
			} else {
				int cellIndex = (cellY % CELLS_PER_SIDE) * CELLS_PER_SIDE + cellX % CELLS_PER_SIDE;
				float h = height(i, cellIndex);
				if (Float.isFinite(h) && Math.abs((long) z - storedCentimetres(sector, h)) <= MAX_HEIGHT_DIFFERENCE_CM) {
					return sector.firstNodeId() + cellIndex;
				}
			}
		}
		return -1;
	}

	/**
	 * Explains a lookup without changing the selected cell or height tolerance: the matching node, or why the point has none.
	 */
	public String describePoint(float[] point) {
		if (!PositionUtil.isFinite(point)) {
			return "NON_FINITE";
		}
		int node = findNodeAtPosition(point);
		if (node >= 0) {
			int sector = sectorIndex(node);
			return "MATCH:id:" + node + ":layer:" + sectors[sector].layer() + ":z:" + height(sector, node - sectorFirstNodeIds[sector]);
		}
		return describeMissingPoint(point);
	}

	/**
	 * Bounded diagnostic lookup of the exact XY cell, never a full-map nearest-node scan.
	 */
	private String describeMissingPoint(float[] point) {
		if (point[0] < 0 || point[1] < 0 || point[0] >= tiles * SECTOR_SIZE_METRES || point[1] >= tiles * SECTOR_SIZE_METRES) {
			return "OUTSIDE_MAP";
		}
		int x = (int) (point[0] / CELL_SIZE_METRES), y = (int) (point[1] / CELL_SIZE_METRES);
		long key = NavigationModel.key(x / CELLS_PER_SIDE, y / CELLS_PER_SIDE, 0);
		int index = Arrays.binarySearch(sectorKeys, key);
		if (index < 0) {
			index = -index - 1;
		}
		StringBuilder detail = new StringBuilder("NO_MATCH");
		int layers = 0;
		for (; index < sectorKeys.length && (sectorKeys[index] >>> LAYER_KEY_BITS) == (key >>> LAYER_KEY_BITS); index++) {
			if (layers++ >= MAX_DIAGNOSTIC_LAYERS) {
				detail.append(":moreLayers");
				break;
			}
			var sector = sectors[index];
			detail.append(":L").append(sector.layer()).append("/kind").append(sector.kind()).append("/z");
			if (!sector.isSparse()) {
				detail.append(height(index, (y % CELLS_PER_SIDE) * CELLS_PER_SIDE + x % CELLS_PER_SIDE));
			} else {
				int records = sector.cells().length;
				int low = 0, high = records;
				while (low < high) {
					int mid = (low + high) >>> 1;
					int cmp = Integer.compare(sector.cellX(mid), x);
					if (cmp == 0) {
						cmp = Integer.compare(sector.cellY(mid), y);
					}
					if (cmp < 0) {
						low = mid + 1;
					} else {
						high = mid;
					}
				}
				int found = 0;
				for (int j = low; j < records && found < MAX_DIAGNOSTIC_RECORDS; j++) {
					if (sector.cellX(j) != x || sector.cellY(j) != y) {
						break;
					}
					if (found++ > 0) {
						detail.append(',');
					}
					detail.append(height(index, j));
				}
				if (found == 0) {
					detail.append("NO_XY_RECORD");
				}
			}
		}
		return layers == 0 ? "NO_SECTOR" : detail.toString();
	}

	/**
	 * The neighbour of the node in a cardinal direction (0 is +X, 1 is +Y, 2 is -X, 3 is -Y), or -1 if there is none. Every link is read here,
	 * so the height step limit {@link #MAX_LINK_STEP_METRES} applies to all kinds of link.
	 */
	public int neighbour(int node, int direction) {
		int i = sectorIndex(node);
		Sector sector = sectors[i];
		int local = node - sectorFirstNodeIds[i];
		float here = height(i, local);
		if (sector.isSparse()) {
			int slot = local * 4 + direction;
			short link = sector.links()[slot];
			if (link == NO_LINK) {
				return -1;
			}
			int target = link == FAR_LINK
					? sector.farLinkTargets()[Arrays.binarySearch(sector.farLinkSlots(), slot)]
					: node + link;
			return reachable(target, here);
		}
		if (!Float.isFinite(here)) {
			return -1;
		}
		int x = local % CELLS_PER_SIDE, y = local / CELLS_PER_SIDE;
		int nx = x + DX[direction], ny = y + DY[direction];
		int target;
		if (nx >= 0 && ny >= 0 && nx < CELLS_PER_SIDE && ny < CELLS_PER_SIDE) {
			if (sector.intraLinks() != null && (sector.intraLinks()[local] & (1 << direction)) == 0) {
				return -1;
			}
			// The target lies in this dense sector, so its height is read with the sector index already known
			int targetLocal = ny * CELLS_PER_SIDE + nx;
			float there = height(i, targetLocal);
			return Float.isFinite(there) && !isSteep(here, there) ? sector.firstNodeId() + targetLocal : -1;
		} else {
			int n = direction % 2 == 0 ? y : x;
			int idx = direction * CELLS_PER_SIDE + n;
			byte layer = sector.edgeLayers()[direction][n];
			if (layer == NO_EDGE_LINK) {
				return -1;
			}
			if (layer == EXPLICIT_EDGE_LINK) {
				target = explicitEdgeTarget(sector, idx);
			} else {
				int neighbourCellX = sector.tileX() * CELLS_PER_SIDE + nx, neighbourCellY = sector.tileY() * CELLS_PER_SIDE + ny;
				int destination = sectorIndex(neighbourCellX / CELLS_PER_SIDE, neighbourCellY / CELLS_PER_SIDE, layer);
				int destinationLocal = (neighbourCellY % CELLS_PER_SIDE) * CELLS_PER_SIDE + neighbourCellX % CELLS_PER_SIDE;
				if (!sectors[destination].isSparse()) {
					// The destination sector is known and dense, so its height is read with its index and no second sector search runs
					float there = height(destination, destinationLocal);
					return Float.isFinite(there) && !isSteep(here, there) ? sectors[destination].firstNodeId() + destinationLocal : -1;
				}
				target = sectors[destination].firstNodeId() + destinationLocal;
			}
		}
		return reachable(target, here);
	}

	/**
	 * The target node when its height is finite and within the height step limit of the height the link starts at, else -1.
	 */
	private int reachable(int target, float from) {
		int j = sectorIndex(target);
		float to = height(j, target - sectorFirstNodeIds[j]);
		return Float.isFinite(to) && !isSteep(from, to) ? target : -1;
	}

	/**
	 * Whether the height difference of a link exceeds {@link #MAX_LINK_STEP_METRES}. A NaN height never counts as too steep, so it does not
	 * block a link by itself.
	 */
	private static boolean isSteep(float from, float to) {
		return Math.abs(from - to) > MAX_LINK_STEP_METRES;
	}

	private static int explicitEdgeTarget(Sector sector, int idx) {
		byte[] indices = sector.explicitEdgeIndices();
		for (int k = 0; k < indices.length; k++) {
			if (indices[k] == idx) {
				return sector.explicitEdgeTargets()[k];
			}
		}
		throw new IllegalStateException("Edge link " + idx + " is not listed");
	}
}
