package com.aionemu.gameserver.services.teleport;

import static com.aionemu.gameserver.services.teleport.HotspotTeleport.isValidPrice;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class HotspotTeleportTest {

	@Test
	void acceptsQuotesWithinTenMetersOfDistanceCost() {
		assertTrue(isValidPrice(387, 1196, 850));
		assertTrue(isValidPrice(387, 1197, 847));
		assertTrue(isValidPrice(387, 1197, 853));
		assertFalse(isValidPrice(387, 1197, 846));
		assertFalse(isValidPrice(387, 1197, 854));
	}

	@Test
	void discardsFractionalMetersBeforeCalculatingPrice() {
		assertTrue(isValidPrice(44, 22.99, 44));
		assertFalse(isValidPrice(44, 22.99, 45));
		assertTrue(isValidPrice(44, 23, 45));
	}

	@Test
	void rejectsInvalidAmountsWithoutOverflow() {
		assertFalse(isValidPrice(387, 1197, Long.MIN_VALUE));
		assertFalse(isValidPrice(387, 1197, Long.MAX_VALUE));
		assertFalse(isValidPrice(387, 1197, 0));
		assertFalse(isValidPrice(387, 1197, -1));
	}
}
