package com.aionemu.gameserver.controllers;

import static org.junit.jupiter.api.Assertions.*;

import java.io.StringReader;

import org.junit.jupiter.api.Test;

import jakarta.xml.bind.JAXB;

import com.aionemu.gameserver.controllers.FlyController.WindstreamEntry;
import com.aionemu.gameserver.model.templates.flypath.FlightPath;
import com.aionemu.gameserver.model.templates.flypath.FlightPath.Type;
import com.aionemu.gameserver.model.templates.flypath.FlyPathEntry;

class WindstreamTest {

	private static class TestFlightPath extends FlightPath {

		private long elapsed;

		TestFlightPath(int id, int progress) {
			super(Type.WINDSTREAM, id, progress);
		}

		@Override
		public long getElapsedTime() {
			return elapsed;
		}
	}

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
		TestFlightPath flight = new TestFlightPath(155001, 11100);
		flight.elapsed = 672;
		assertTrue(flight.isProgressReachable(11100));
		assertFalse(flight.isProgressReachable(0));
		assertFalse(flight.isProgressReachable(Integer.MIN_VALUE));
		assertFalse(flight.isProgressReachable(17500));
		flight.setDistance(11772);
		assertFalse(flight.isProgressReachable(11100));
		assertTrue(flight.isProgressReachable(11772));
		assertTrue(flight.isProgressReachable(12272));
		assertFalse(flight.isProgressReachable(12273));
	}

	@Test
	void onlyTheLastPartOfThePathAllowsLanding() {
		FlightPath flight = new FlightPath(Type.WINDSTREAM, 155001, 11100);
		assertFalse(flight.hasReachedEnd(17500));
		flight.setDistance(16999);
		assertFalse(flight.hasReachedEnd(17500));
		flight.setDistance(17000);
		assertTrue(flight.hasReachedEnd(17500));
	}

	@Test
	void rejectedFinalUpdateAllowsRecoveryButNeverGrantsLanding() {
		TestFlightPath flight = new TestFlightPath(153001, 600);
		flight.setDistance(17400);
		flight.elapsed = 16899;
		assertFalse(flight.isProgressReachable(18000));
		assertFalse(flight.hasFlightTimeElapsed(18000));
		flight.elapsed = 17399;
		assertFalse(flight.hasFlightTimeElapsed(18000));
		flight.elapsed = 17400;
		assertTrue(flight.hasFlightTimeElapsed(18000));
		assertFalse(flight.hasReachedEnd(18000));
	}

	@Test
	void recoveryAccountsForMidPathEntryAndOnlyCreditedBoostTime() {
		TestFlightPath flight = new TestFlightPath(159001, 11000);
		assertTrue(flight.startBoost(12000));
		flight.setDistance(20000);
		flight.elapsed = 12499;
		assertFalse(flight.hasFlightTimeElapsed(26000));
		flight.elapsed = 12500;
		assertTrue(flight.hasFlightTimeElapsed(26000));
		assertFalse(flight.hasReachedEnd(26000));
	}

	@Test
	void lastSegmentUsesTheRemainingSequenceTime() {
		FlyPathEntry path = JAXB.unmarshal(new StringReader("""
			<flypath_location time="1.5" ex="30" ey="20" ez="10">
				<windstream_point x="0" y="0" z="0"/>
				<windstream_point x="10" y="20" z="30"/>
			</flypath_location>
			"""), FlyPathEntry.class);
		assertEquals(5, path.getWindstreamPosition(500).getX());
		assertEquals(10, path.getWindstreamPosition(1000).getX());
		var midpoint = path.getWindstreamPosition(1250);
		assertEquals(20, midpoint.getX());
		assertEquals(20, midpoint.getY());
		assertEquals(20, midpoint.getZ());
		assertEquals(30, path.getWindstreamPosition(1500).getX());
		assertEquals(30, path.getWindstreamPosition(1600).getX());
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
	void missingBoostEndDoesNotBlockTheNextBoostOrDoubleItsGain() {
		FlightPath flight = new FlightPath(Type.WINDSTREAM, 159001, 600);
		assertTrue(flight.startBoost(2000));
		assertFalse(flight.startBoost(16999));
		assertEquals(2500, flight.getBoostGain(17000));
		assertTrue(flight.startBoost(17000));
		assertEquals(2500, flight.getBoostGain(17000));
		assertFalse(flight.endBoost(7000));
		assertEquals(3000, flight.getBoostGain(18000));
		assertTrue(flight.endBoost(18000));
		assertEquals(3000, flight.getBoostGain(18000));
	}

	@Test
	void overlappingOrReversedBoostsCannotChangeTheGain() {
		FlightPath flight = new FlightPath(Type.WINDSTREAM, 77001, 0);
		assertFalse(flight.endBoost(1000));
		assertTrue(flight.startBoost(2000));
		assertFalse(flight.endBoost(1000));
		assertTrue(flight.endBoost(7000));
		assertFalse(flight.endBoost(8000));
		assertFalse(flight.startBoost(16999));
		assertTrue(flight.startBoost(17000));
		assertEquals(3000, flight.getBoostGain(18000));
	}
}
