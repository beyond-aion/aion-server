package com.aionemu.gameserver.geoEngine.navigation.search;

import java.util.Arrays;

/**
 * Search nodes with their g, f and parent, and the open list. The open list is a binary heap of slots in ascending f.
 * Among entries of equal f the one inserted last comes first. Every insert takes a new insertion number, so a
 * node that is unlinked and inserted again counts as newly inserted. Each slot keeps its heap position, so
 * unlinking any slot takes logarithmic time.
 *
 * <p>The node-to-slot lookup is an open-addressing hash table on primitive arrays with linear probing.
 * Its capacity is a power of two of at least twice POOL_CAPACITY, so it never fills. An entry counts only
 * while its stamp equals the generation of the pool, so {@link #reset} clears the table by changing the generation.
 * The position arrays of the slots are kept across searches.
 */
final class SearchMemory {

	// Search nodes per search. Once it is full, new neighbours are dropped without any notice.
	static final int POOL_CAPACITY = 0x5000;
	static final int INITIAL_POOL_CAPACITY = 256;

	private static final int SLOT_TABLE_CAPACITY = Integer.highestOneBit(2 * POOL_CAPACITY - 1) << 1;

	int[] nodeIds = new int[0], parent = new int[0];
	float[] g = new float[0], f = new float[0];
	float[][] positions = new float[0][];
	boolean[] closed = new boolean[0];
	// In the open list. A slot that is neither open nor closed is unvisited (state 0).
	boolean[] open = new boolean[0];
	// The open list: the slots as a binary heap ordered by f and then by insertion (see isBefore), and the heap index of each slot (-1 when it is not open).
	int[] heap = new int[0], heapPosition = new int[0];
	// Insertion number of the latest insert of each slot. A larger number is inserted later and comes first among equal f.
	long[] insertionNumbers = new long[0];
	// Slot of each table entry, valid while its stamp equals the generation.
	final int[] tableSlots = new int[SLOT_TABLE_CAPACITY];
	final int[] tableStamps = new int[SLOT_TABLE_CAPACITY];
	int generation = 1;
	// True while a search uses this pool. See find.
	boolean inUse;
	int size;
	int heapSize;
	long insertions;

	/**
	 * Brings the pool to the state of a new pool: no slots, an empty open list and an empty table. The arrays of the slots are kept,
	 * so their position arrays are reused.
	 */
	void reset() {
		size = 0;
		heapSize = 0;
		if (generation == Integer.MAX_VALUE) {
			Arrays.fill(tableStamps, 0);
			generation = 0;
		}
		generation++;
	}

	/**
	 * A new slot for the node, or -1 once the pool is full. The caller writes the position into {@code positions[slot]}.
	 */
	int add(int node) {
		if (size == POOL_CAPACITY) {
			return -1;
		}
		if (size == nodeIds.length) {
			grow();
		}
		int slot = size++;
		nodeIds[slot] = node;
		parent[slot] = -1;
		heapPosition[slot] = -1;
		if (positions[slot] == null) {
			positions[slot] = new float[3];
		}
		closed[slot] = false;
		open[slot] = false;
		indexSlot(node, slot);
		return slot;
	}

	private void grow() {
		int capacity = Math.clamp(nodeIds.length * 2L, INITIAL_POOL_CAPACITY, POOL_CAPACITY);
		nodeIds = Arrays.copyOf(nodeIds, capacity);
		parent = Arrays.copyOf(parent, capacity);
		heap = Arrays.copyOf(heap, capacity);
		heapPosition = Arrays.copyOf(heapPosition, capacity);
		insertionNumbers = Arrays.copyOf(insertionNumbers, capacity);
		g = Arrays.copyOf(g, capacity);
		f = Arrays.copyOf(f, capacity);
		positions = Arrays.copyOf(positions, capacity);
		closed = Arrays.copyOf(closed, capacity);
		open = Arrays.copyOf(open, capacity);
	}

	/**
	 * The slot of the node, or -1 when the node has none in this search.
	 */
	int slotOf(int node) {
		int mask = tableSlots.length - 1;
		int index = hashOf(node) & mask;
		while (tableStamps[index] == generation) {
			int slot = tableSlots[index];
			if (nodeIds[slot] == node) {
				return slot;
			}
			index = (index + 1) & mask;
		}
		return -1;
	}

	/**
	 * Records the slot of a node that has none yet, in the first free entry of its probe sequence.
	 */
	private void indexSlot(int node, int slot) {
		int mask = tableSlots.length - 1;
		int index = hashOf(node) & mask;
		while (tableStamps[index] == generation) {
			index = (index + 1) & mask;
		}
		tableStamps[index] = generation;
		tableSlots[index] = slot;
	}

	private static int hashOf(int node) {
		int hash = node * 0x9E3779B1;
		return hash ^ (hash >>> 16);
	}

	/**
	 * Puts an open slot into the open list. Its f must be set already. The slot is taken as newly inserted.
	 */
	void insert(int slot) {
		open[slot] = true;
		insertionNumbers[slot] = ++insertions;
		heap[heapSize] = slot;
		heapPosition[slot] = heapSize;
		heapSize++;
		raise(heapSize - 1);
	}

	/**
	 * Takes an open slot out of the open list, wherever it is.
	 */
	void unlink(int slot) {
		int index = heapPosition[slot];
		int last = --heapSize;
		if (index != last) {
			int moved = heap[last];
			place(moved, index);
			if (index > 0 && isBefore(moved, heap[(index - 1) >>> 1])) {
				raise(index);
			} else {
				sink(index);
			}
		}
		heapPosition[slot] = -1;
		open[slot] = false;
	}

	/**
	 * The slot at the head of the open list, or -1 when the list is empty.
	 */
	int pop() {
		if (heapSize == 0) {
			return -1;
		}
		int slot = heap[0];
		unlink(slot);
		return slot;
	}

	/**
	 * Whether slot a comes before slot b in the open list: smaller f first, and among equal f the later insertion first.
	 */
	private boolean isBefore(int a, int b) {
		return f[a] < f[b] || f[a] == f[b] && insertionNumbers[a] > insertionNumbers[b];
	}

	private void place(int slot, int index) {
		heap[index] = slot;
		heapPosition[slot] = index;
	}

	/**
	 * Moves the heap entry at the index up while it comes before its parent.
	 */
	private void raise(int index) {
		int moving = heap[index];
		while (index > 0) {
			int parentIndex = (index - 1) >>> 1;
			int above = heap[parentIndex];
			if (!isBefore(moving, above)) {
				break;
			}
			place(above, index);
			index = parentIndex;
		}
		place(moving, index);
	}

	/**
	 * Moves the heap entry at the index down while a child comes before it.
	 */
	private void sink(int index) {
		int moving = heap[index];
		while (true) {
			int child = 2 * index + 1;
			if (child >= heapSize) {
				break;
			}
			if (child + 1 < heapSize && isBefore(heap[child + 1], heap[child])) {
				child++;
			}
			if (!isBefore(heap[child], moving)) {
				break;
			}
			place(heap[child], index);
			index = child;
		}
		place(moving, index);
	}
}
