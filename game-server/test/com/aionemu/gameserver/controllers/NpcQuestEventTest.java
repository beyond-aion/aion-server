package com.aionemu.gameserver.controllers;

import static org.junit.jupiter.api.Assertions.*;

import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

class NpcQuestEventTest {

	@Test
	void concurrentHitsAndTeamCreditClaimEachEncounterOnlyOnce() {
		var boss = new NpcController();
		long claims = IntStream.range(0, 32).parallel().filter(i -> boss.claimQuestEvent(24030)).count();
		assertEquals(1, claims);
		assertFalse(boss.claimQuestEvent(24030));
		assertTrue(boss.claimQuestEvent(2099));
		assertTrue(new NpcController().claimQuestEvent(24030));
	}
}
