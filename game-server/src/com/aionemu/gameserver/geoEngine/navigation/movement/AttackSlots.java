package com.aionemu.gameserver.geoEngine.navigation.movement;

import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Attacker slots of a defender (the no-collision attack directions of the original). A defender has eight slots,
 * each with the id of an attacker and the time the attacker took it. A slot is free when it is empty or its time is 600 s old. The slot
 * gives the attacker a direction index around the defender, so attackers do not stand on the same side.
 *
 * <p>The sector of a direction index is derived from the boundaries: direction 8, 23, ..., 113 start a new sector of 15 indices.
 */
public final class AttackSlots {

	/** Number of slots per defender (8 entries). */
	static final int SLOTS = 8;
	/** Age in milliseconds after which a slot is free (600000). */
	static final long EXPIRY_MS = 600000L;
	/** Order in which the slots are tried, relative to the sector of the attacker. */
	private static final int[] PROBE_ORDER = { 0, 1, 7, 2, 6, 3, 5, 4 };
	/** Width of a sector in direction indices, 45 degrees. */
	private static final int SECTOR_WIDTH = 15;
	/** Smallest offset in x and y for which the direction is defined (0.05). */
	private static final float MIN_OFFSET = 0.05f;

	private final LongSupplier clockMs;
	/** Allocated on the first call of assign, most creatures never attack. */
	private int[] attackerIds;
	private long[] times;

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
	 * Gives the attacker a slot and returns its direction index. The attacker's old slot is cleared first. The first probed slot keeps the
	 * direction index of the attacker. Another slot returns 15 times its number, which is the direction index of its sector. When no slot is
	 * free, the direction index is returned and the attacker gets no entry.
	 *
	 * @param defenderPos position of the defender {x, y, z}
	 * @param attackerPos position of the attacker {x, y, z}
	 * @param attackerId  object id of the attacker
	 * @return the direction index for the attacker
	 */
	public synchronized int assign(float[] defenderPos, float[] attackerPos, int attackerId) {
		if (attackerIds == null) {
			attackerIds = new int[SLOTS];
			times = new long[SLOTS];
		}
		for (int i = 0; i < SLOTS; i++) {
			if (attackerIds[i] == attackerId) {
				attackerIds[i] = 0;
				times[i] = 0;
			}
		}
		int dir = directionIndex(defenderPos, attackerPos, 0);
		// Sector boundaries at 8 + 15 k: (dir + 7) / 15, wrapped to the eight sectors.
		int sector = ((dir + 7) / SECTOR_WIDTH) % SLOTS;
		long now = clockMs.getAsLong();
		for (int k = 0; k < SLOTS; k++) {
			int slot = (PROBE_ORDER[k] + sector) & (SLOTS - 1);
			if (attackerIds[slot] == 0 || times[slot] + EXPIRY_MS < now) {
				attackerIds[slot] = attackerId;
				times[slot] = now;
				return k == 0 ? dir : SECTOR_WIDTH * slot;
			}
		}
		return dir;
	}

	/**
	 * Frees the slot of an attacker: the owner is cleared, the time is kept.
	 * Called when the attacker leaves the attack state.
	 *
	 * @param attackerId object id of the attacker
	 */
	public synchronized void release(int attackerId) {
		if (attackerIds == null) {
			return;
		}
		for (int i = 0; i < SLOTS; i++) {
			if (attackerIds[i] == attackerId) {
				attackerIds[i] = 0;
			}
		}
	}

	/**
	 * Number of attackers with a slot that is not expired.
	 */
	public synchronized int count() {
		if (attackerIds == null) {
			return 0;
		}
		long now = clockMs.getAsLong();
		int n = 0;
		for (int i = 0; i < SLOTS; i++) {
			if (attackerIds[i] != 0 && times[i] + EXPIRY_MS >= now) {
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
