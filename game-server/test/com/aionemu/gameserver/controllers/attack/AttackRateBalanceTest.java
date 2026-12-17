package com.aionemu.gameserver.controllers.attack;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;

import org.junit.jupiter.api.Test;

public class AttackRateBalanceTest {

	private static final int ATTACK_SPEED = 2000;

	/**
	 * Sends attacks at the given intervals and returns the time the accepted ones span, per accepted attack.
	 */
	private static double acceptedEvery(long[] intervals, int[] dropped) {
		AttackRateBalance balance = new AttackRateBalance();
		long now = 1_000_000, firstAccepted = -1, lastAccepted = -1;
		int accepted = 0;
		for (int i = 0; i <= intervals.length; i++) {
			if (i > 0)
				now += intervals[i - 1];
			if (!balance.tryAccept(balance.takeInterval(now), ATTACK_SPEED)) {
				dropped[0]++;
				continue;
			}
			if (firstAccepted < 0)
				firstAccepted = now;
			lastAccepted = now;
			accepted++;
		}
		return (lastAccepted - firstAccepted) / (double) (accepted - 1);
	}

	/**
	 * Intervals of a client that sends every attack on time, each arriving up to the given delay late.
	 */
	private static long[] delayedOnTimeIntervals(int maxDelay) {
		Random random = new Random(1);
		long[] intervals = new long[2000];
		long sent = 0, arrived = 0;
		for (int i = 0; i < intervals.length; i++) {
			sent += ATTACK_SPEED;
			long arrival = Math.max(arrived, sent + random.nextInt(maxDelay + 1));
			intervals[i] = arrival - arrived - (i == 0 ? sent - ATTACK_SPEED : 0);
			arrived = arrival;
		}
		return intervals;
	}

	@Test
	public void forgivesJitter() {
		int maxDelay = ATTACK_SPEED * AttackRateBalance.LATENESS_BANK_PERCENT / 100 + AttackRateBalance.MAX_HEAD_START_MILLIS - ATTACK_SPEED / 100;
		for (int delay : new int[] { 140, maxDelay }) {
			int[] dropped = { 0 };
			acceptedEvery(delayedOnTimeIntervals(delay), dropped);
			assertEquals(0, dropped[0], "dropped with delays up to " + delay + " ms");
		}
	}

	@Test
	public void forgivesALatePacketFollowedByAnOnTimeOne() {
		for (int delay : new int[] { 170, 400, ATTACK_SPEED / 2 }) {
			long[] intervals = { ATTACK_SPEED, ATTACK_SPEED + delay, ATTACK_SPEED - delay, ATTACK_SPEED };
			int[] dropped = { 0 };
			acceptedEvery(intervals, dropped);
			assertEquals(0, dropped[0], "dropped after a packet " + delay + " ms late");
		}
	}

	@Test
	public void banksAtMostTheCapAfterAPause() {
		int bank = ATTACK_SPEED * AttackRateBalance.LATENESS_BANK_PERCENT / 100;
		int[] dropped = { 0 };
		// the earliest second attack the bank and the head start allow after a pause, and one a millisecond earlier
		acceptedEvery(new long[] { 60_000, ATTACK_SPEED - ATTACK_SPEED / 100 - bank - AttackRateBalance.MAX_HEAD_START_MILLIS }, dropped);
		assertEquals(0, dropped[0]);
		acceptedEvery(new long[] { 60_000, ATTACK_SPEED - ATTACK_SPEED / 100 - bank - AttackRateBalance.MAX_HEAD_START_MILLIS - 1 }, dropped);
		assertEquals(1, dropped[0]);
	}

	@Test
	public void gainsNoRateFromPauses() {
		int bank = ATTACK_SPEED * AttackRateBalance.LATENESS_BANK_PERCENT / 100;
		for (int early : new int[] { 0, 500, 960, 1500 }) {
			long[] intervals = new long[600];
			for (int i = 0; i < intervals.length; i++) // a pause that fills the bank, then an attack that spends it
				intervals[i] = i % 2 == 0 ? ATTACK_SPEED + bank : early;
			int[] dropped = { 0 };
			double every = acceptedEvery(intervals, dropped);
			assertTrue(every >= ATTACK_SPEED * 0.99 - 5, early + " ms after a pause got an attack every " + every + " ms");
		}
	}

	@Test
	public void holdsAFasterClientToItsAttackSpeed() {
		for (int early : new int[] { 50, 100, 400 }) {
			long[] intervals = new long[500];
			java.util.Arrays.fill(intervals, ATTACK_SPEED - early);
			int[] dropped = { 0 };
			double every = acceptedEvery(intervals, dropped);
			assertTrue(dropped[0] > 0, early + " ms early was never dropped");
			// NaN: at most one attack went through
			assertTrue(Double.isNaN(every) || every >= ATTACK_SPEED * 0.99, early + " ms early got an attack every " + every + " ms");
		}
	}

	@Test
	public void leavesAtMostTheDeadBand() {
		long[] intervals = new long[500];
		java.util.Arrays.fill(intervals, ATTACK_SPEED - ATTACK_SPEED / 100);
		int[] dropped = { 0 };
		assertEquals(ATTACK_SPEED * 0.99, acceptedEvery(intervals, dropped), 0.01);
		assertEquals(0, dropped[0]);
	}
}
