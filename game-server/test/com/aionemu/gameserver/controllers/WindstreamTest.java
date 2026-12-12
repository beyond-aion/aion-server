package com.aionemu.gameserver.controllers;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.controllers.FlyController.WindstreamEntry;
import com.aionemu.gameserver.model.templates.flypath.FlightPath;
import com.aionemu.gameserver.model.templates.flypath.FlightPath.Type;

class WindstreamTest {

	@Test
	void confirmationMustMatchTheAcceptedEntryBeforeItExpires() {
		WindstreamEntry entry = new WindstreamEntry(78001, 600, 5000);
		assertTrue(entry.matches(78001, 600, 1190));
		assertFalse(entry.matches(78002, 600, 1190));
		assertFalse(entry.matches(78001, 700, 1190));
		assertFalse(entry.matches(78001, 600, 5001));
	}

	@Test
	void progressCannotGoBackOrSkipAheadFromAMidPathEntry() {
		FlightPath flight = new FlightPath(Type.WINDSTREAM, 155001, 11100);
		assertTrue(flight.isProgressReachable(11100));
		assertFalse(flight.isProgressReachable(0));
		assertFalse(flight.isProgressReachable(Integer.MIN_VALUE));
		assertFalse(flight.isProgressReachable(17500));
		flight.setDistance(11772);
		assertFalse(flight.isProgressReachable(11100));
		assertTrue(flight.isProgressReachable(11772));
	}

	@Test
	void onlyTheLastPartOfThePathAllowsLanding() {
		FlightPath flight = new FlightPath(Type.WINDSTREAM, 155001, 11100);
		assertFalse(flight.hasReachedEnd(17500));
		flight.setDistance(17491);
		assertTrue(flight.hasReachedEnd(17500));
	}

	@Test
	void landingIncludesTheGainFromACompletedBoost() {
		FlightPath flight = new FlightPath(Type.WINDSTREAM, 78001, 600);
		assertTrue(flight.startBoost(2162));
		flight.setDistance(7162);
		assertEquals(2500, flight.getBoostGain(7162));
		assertFalse(flight.hasReachedEnd(14300));
		assertTrue(flight.endBoost(7162));
		flight.setDistance(11865);
		assertTrue(flight.hasReachedEnd(14300));
	}

	@Test
	void missingOrLateBoostEndCannotExtendTheBoost() {
		FlightPath flight = new FlightPath(Type.WINDSTREAM, 77001, 0);
		assertTrue(flight.startBoost(2000));
		flight.setDistance(18000);
		assertEquals(2500, flight.getBoostGain(18000));
		assertTrue(flight.hasReachedEnd(20500));
		assertFalse(flight.hasReachedEnd(24000));
		assertTrue(flight.endBoost(18000));
		assertEquals(2500, flight.getBoostGain(18000));
	}

	@Test
	void overlappingOrReversedBoostsCannotChangeTheGain() {
		FlightPath flight = new FlightPath(Type.WINDSTREAM, 77001, 0);
		assertFalse(flight.endBoost(1000));
		assertTrue(flight.startBoost(2000));
		assertFalse(flight.endBoost(1000));
		assertFalse(flight.startBoost(17000));
		assertTrue(flight.endBoost(7000));
		assertFalse(flight.endBoost(8000));
		assertFalse(flight.startBoost(16999));
		assertTrue(flight.startBoost(17000));
		assertEquals(3000, flight.getBoostGain(18000));
	}
}
