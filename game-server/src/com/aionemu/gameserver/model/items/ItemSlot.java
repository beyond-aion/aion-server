package com.aionemu.gameserver.model.items;

import java.util.ArrayList;
import java.util.List;

/**
 * This enum is defining inventory slots, to which items can be equipped.
 * 
 * @author Luno, xTz
 */
public enum ItemSlot {
	MAIN_HAND(1L),
	SUB_HAND(1L << 1),
	HELMET(1L << 2),
	TORSO(1L << 3),
	GLOVES(1L << 4),
	BOOTS(1L << 5),
	EARRINGS_LEFT(1L << 6),
	EARRINGS_RIGHT(1L << 7),
	RING_LEFT(1L << 8),
	RING_RIGHT(1L << 9),
	NECKLACE(1L << 10),
	SHOULDER(1L << 11),
	PANTS(1L << 12),
	POWER_SHARD_RIGHT(1L << 13),
	POWER_SHARD_LEFT(1L << 14),
	WINGS(1L << 15),
	WAIST(1L << 16),
	MAIN_OFF_HAND(1L << 17),
	SUB_OFF_HAND(1L << 18),
	PLUME(1L << 19),

	// STIGMA slots
	STIGMA1(1L << 30),
	STIGMA2(1L << 31),
	STIGMA3(1L << 32),
	ADV_STIGMA1(1L << 33),
	ADV_STIGMA2(1L << 34),
	ADV_STIGMA3(1L << 35),

	// combo
	MAIN_OR_SUB(MAIN_HAND, SUB_HAND),
	MAIN_OFF_OR_SUB_OFF(MAIN_OFF_HAND, SUB_OFF_HAND),
	EARRING_RIGHT_OR_LEFT(EARRINGS_LEFT, EARRINGS_RIGHT),
	RING_RIGHT_OR_LEFT(RING_LEFT, RING_RIGHT),
	SHARD_RIGHT_OR_LEFT(POWER_SHARD_LEFT, POWER_SHARD_RIGHT),
	RIGHT_HAND(MAIN_HAND, MAIN_OFF_HAND),
	LEFT_HAND(SUB_HAND, SUB_OFF_HAND),
	VISIBLE(MAIN_OR_SUB, HELMET, TORSO, GLOVES, BOOTS, EARRING_RIGHT_OR_LEFT, NECKLACE, SHOULDER, PANTS, SHARD_RIGHT_OR_LEFT, WINGS, PLUME), // rings were designed to be visible (at the players thumbs), but they have no skins
	REGULAR_STIGMAS(STIGMA1, STIGMA2, STIGMA3),
	ADVANCED_STIGMAS(ADV_STIGMA1, ADV_STIGMA2, ADV_STIGMA3),
	ALL_STIGMA(REGULAR_STIGMAS, ADVANCED_STIGMAS);

	private final long slotIdMask;
	private final boolean combo;

	ItemSlot(long mask) {
		slotIdMask = mask;
		combo = false;
	}

	ItemSlot(ItemSlot firstSlot, ItemSlot secondSlot, ItemSlot... moreSlots) {
		long mask = firstSlot.slotIdMask | secondSlot.slotIdMask;
		for (ItemSlot itemSlot : moreSlots)
			mask |= itemSlot.slotIdMask;
		this.slotIdMask = mask;
		this.combo = true;
	}

	public long getSlotIdMask() {
		return slotIdMask;
	}

	public boolean isCombo() {
		return combo;
	}

	public static boolean isAdvancedStigma(long slot) {
		return (ADVANCED_STIGMAS.slotIdMask & slot) == slot;
	}

	public static boolean isRegularStigma(long slot) {
		return (REGULAR_STIGMAS.slotIdMask & slot) == slot;
	}

	public static boolean isStigma(long slot) {
		return (ALL_STIGMA.slotIdMask & slot) == slot;
	}

	public static boolean isVisible(long slot) {
		return (VISIBLE.slotIdMask & slot) == slot;
	}

	public static boolean isTwoHandedWeapon(long slot) {
		return (slot & MAIN_OR_SUB.slotIdMask) == MAIN_OR_SUB.slotIdMask || (slot & MAIN_OFF_OR_SUB_OFF.slotIdMask) == MAIN_OFF_OR_SUB_OFF.slotIdMask;
	}

	public static byte getEquipmentSlotType(long slot) {
		if (!isVisible(slot))
			return 0; // not equippable

		long leftSlotMask = SUB_HAND.slotIdMask | EARRINGS_LEFT.slotIdMask | RING_LEFT.slotIdMask | POWER_SHARD_LEFT.slotIdMask | SUB_OFF_HAND.slotIdMask;
		if ((slot & leftSlotMask) == 0 || isTwoHandedWeapon(slot))
			return 1; // default (right-hand) slot

		return 2; // secondary (left-hand) slot
	}

	public static ItemSlot[] getSlotsFor(long slotIdMask) {
		if (slotIdMask == 0)
			throw new IllegalArgumentException("slotIdMask cannot be 0");
		List<ItemSlot> slots = new ArrayList<>();
		for (ItemSlot itemSlot : values()) {
			if (!itemSlot.isCombo() && (slotIdMask & itemSlot.slotIdMask) == itemSlot.slotIdMask)
				slots.add(itemSlot);
		}
		return slots.toArray(ItemSlot[]::new);
	}

	public static ItemSlot getSlotFor(long slot) {
		return getSlotsFor(slot)[0];
	}
}
