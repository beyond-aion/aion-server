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

	@Test
	public void forgivesJitter() {
		Random random = new Random(1);
		long[] intervals = new long[2000];
		long sent = 0, arrived = 0;
		for (int i = 0; i < intervals.length; i++) { // sent on time, each arriving 0..140 ms late
			sent += ATTACK_SPEED;
			long arrival = Math.max(arrived, sent + random.nextInt(141));
			intervals[i] = arrival - arrived - (i == 0 ? sent - ATTACK_SPEED : 0);
			arrived = arrival;
		}
		int[] dropped = { 0 };
		acceptedEvery(intervals, dropped);
		assertEquals(0, dropped[0]);
	}

	@Test
	public void forgivesOneLongDelay() {
		long[] intervals = { ATTACK_SPEED, ATTACK_SPEED + 140, ATTACK_SPEED - 140, ATTACK_SPEED };
		int[] dropped = { 0 };
		acceptedEvery(intervals, dropped);
		assertEquals(0, dropped[0]);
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
