package com.aionemu.gameserver.geoEngine.navigation.movement;

import java.util.Arrays;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Attacker slots of a defender (the no-collision attack directions of the original). A defender has one ring of eight slots. Each
 * attacker holds at most one entry: its object id, the time it took the slot and the slot number. An entry is live for 600 s after
 * it was taken. The slot gives the attacker a direction index around the defender, so attackers do not stand on the same side.
 *
 * <p>An attacker takes the first free slot in probe order, starting at the slot of its own sector. When all eight slots hold an
 * attacker, it takes the slot with the fewest attackers, the first one in probe order on a tie. So several attackers can share a
 * slot, and every attacker gets a slot.
 *
 * <p>The sector of a direction index is derived from the boundaries: direction 8, 23, ..., 113 start a new sector of 15 indices.
 */
public final class AttackSlots {

	/** Number of slots per defender (8 entries). */
	static final int SLOTS = 8;
	/** Age in milliseconds after which an entry is expired (600000). */
	static final long EXPIRY_MS = 600000L;
	/** Initial capacity of the entry arrays, grown by doubling. */
	private static final int INITIAL_CAPACITY = 8;
	/** Order in which the slots are tried, relative to the sector of the attacker. */
	private static final int[] PROBE_ORDER = { 0, 1, 7, 2, 6, 3, 5, 4 };
	/** Width of a sector in direction indices, 45 degrees. */
	private static final int SECTOR_WIDTH = 15;
	/** Smallest offset in x and y for which the direction is defined (0.05). */
	private static final float MIN_OFFSET = 0.05f;

	private final LongSupplier clockMs;
	/** Entries in use are the first {@code size} positions. Allocated on the first assign, most creatures never attack. */
	private int[] attackerIds;
	private long[] times;
	private byte[] slotOf;
	private int size;

	/**
	 * @param clockMs clock in milliseconds
	 */
	public AttackSlots(LongSupplier clockMs) {
		this.clockMs = Objects.requireNonNull(clockMs);
	}

	/** Slots with the system clock. */
	public AttackSlots() {
		this(System::currentTimeMillis);
	}

	/**
	 * Gives the attacker a slot and returns its direction index. The attacker's old entry is removed first. A live entry of the same attacker
	 * gives back its slot. Otherwise the first free slot in probe order is taken, or, when no slot is free, the least loaded one. The probed
	 * slot keeps the direction index of the attacker, another slot returns 15 times its number, which is the direction index of its sector.
	 *
	 * @param defenderPos position of the defender {x, y, z}
	 * @param attackerPos position of the attacker {x, y, z}
	 * @param attackerId  object id of the attacker
	 * @return the direction index for the attacker
	 */
	public synchronized int assign(float[] defenderPos, float[] attackerPos, int attackerId) {
		long now = clockMs.getAsLong();
		int ownSlot = removeEntries(attackerId, now);
		int dir = directionIndex(defenderPos, attackerPos, 0);
		// Sector boundaries at 8 + 15 k: (dir + 7) / 15, wrapped to the eight sectors.
		int sector = ((dir + 7) / SECTOR_WIDTH) % SLOTS;
		int probe = ownSlot >= 0 ? probeOf(ownSlot, sector) : leastLoadedProbe(sector);
		int slot = (PROBE_ORDER[probe] + sector) & (SLOTS - 1);
		add(attackerId, now, slot);
		return probe == 0 ? dir : SECTOR_WIDTH * slot;
	}

	/**
	 * Removes the entry of an attacker. Other attackers stay, only the expired entries are dropped with it. Called when the attacker leaves
	 * the attack state.
	 *
	 * @param attackerId object id of the attacker
	 */
	public synchronized void release(int attackerId) {
		removeEntries(attackerId, clockMs.getAsLong());
	}

	/**
	 * Number of attackers with a live entry, that is an entry not expired.
	 */
	public synchronized int count() {
		long now = clockMs.getAsLong();
		int n = 0;
		for (int i = 0; i < size; i++) {
			if (times[i] + EXPIRY_MS >= now) {
				n++;
			}
		}
		return n;
	}

	/**
	 * Drops the expired entries and the entry of the attacker. Returns the slot of the attacker's entry when it was live, otherwise -1.
	 */
	private int removeEntries(int attackerId, long now) {
		int ownSlot = -1;
		int kept = 0;
		for (int i = 0; i < size; i++) {
			boolean live = times[i] + EXPIRY_MS >= now;
			if (attackerIds[i] == attackerId) {
				if (live) {
					ownSlot = slotOf[i];
				}
				continue;
			}
			if (!live) {
				continue;
			}
			attackerIds[kept] = attackerIds[i];
			times[kept] = times[i];
			slotOf[kept] = slotOf[i];
			kept++;
		}
		size = kept;
		return ownSlot;
	}

	/**
	 * Appends an entry. The arrays are allocated on the first entry and doubled when they are full.
	 */
	private void add(int attackerId, long now, int slot) {
		if (attackerIds == null) {
			attackerIds = new int[INITIAL_CAPACITY];
			times = new long[INITIAL_CAPACITY];
			slotOf = new byte[INITIAL_CAPACITY];
		} else if (size == attackerIds.length) {
			int capacity = size * 2;
			attackerIds = Arrays.copyOf(attackerIds, capacity);
			times = Arrays.copyOf(times, capacity);
			slotOf = Arrays.copyOf(slotOf, capacity);
		}
		attackerIds[size] = attackerId;
		times[size] = now;
		slotOf[size] = (byte) slot;
		size++;
	}

	/**
	 * Probe index of the slot in the probe order that starts at the sector.
	 */
	private static int probeOf(int slot, int sector) {
		for (int k = 0; k < SLOTS; k++) {
			if (((PROBE_ORDER[k] + sector) & (SLOTS - 1)) == slot) {
				return k;
			}
		}
		return 0;
	}

	/**
	 * Probe index of the first free slot in probe order, or of the slot with the fewest entries when all slots are taken. The entries
	 * must be live already, see {@link #removeEntries}.
	 */
	private int leastLoadedProbe(int sector) {
		int best = 0;
		int bestLoad = Integer.MAX_VALUE;
		for (int k = 0; k < SLOTS; k++) {
			int load = loadOf((PROBE_ORDER[k] + sector) & (SLOTS - 1));
			if (load < bestLoad) {
				best = k;
				bestLoad = load;
				if (load == 0) {
					break;
				}
			}
		}
		return best;
	}

	/**
	 * Number of entries in the slot.
	 */
	private int loadOf(int slot) {
		int n = 0;
		for (int i = 0; i < size; i++) {
			if (slotOf[i] == slot) {
				n++;
			}
		}
		return n;
	}

	/**
	 * Direction index 0 to 119 of the direction from {@code from} to {@code to}, counter-clockwise from +x. Returns {@code mode} when both offsets in x and y are below 0.05 m.
	 *
	 * @param from position {x, y, z}
	 * @param to   position {x, y, z}
	 * @param mode value returned for the zero direction
	 */
	public static int directionIndex(float[] from, float[] to, int mode) {
		float dx = to[0] - from[0];
		float dy = to[1] - from[1];
		if (Math.abs(dx) < MIN_OFFSET && Math.abs(dy) < MIN_OFFSET) {
			return mode;
		}
		float angle = (float) Math.atan2(dy, dx);
		int raw = (int) ((angle * -180f) / (float) Math.PI);
		int degrees = (360 - raw) % 360;
		return degrees / 3;
	}
}
