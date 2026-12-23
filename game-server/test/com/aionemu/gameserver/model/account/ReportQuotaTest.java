package com.aionemu.gameserver.model.account;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;

import org.junit.jupiter.api.Test;

class ReportQuotaTest {

	private static final long INTERVAL = Duration.ofMinutes(30).toMillis();

	@Test
	void startsFullAndStopsAtZero() {
		ReportQuota quota = ReportQuota.full(0);
		assertEquals(20, quota.remaining());
		for (int i = quota.remaining(); i > 0; i--) {
			assertEquals(i, quota.remaining());
			quota = quota.use();
		}
		assertEquals(0, quota.remaining());
		assertThrows(IllegalStateException.class, quota::use);
	}

	@Test
	void recoversOnlyWholeIntervalsAndKeepsTheRemainder() {
		ReportQuota quota = new ReportQuota(0, 0);
		assertEquals(0, quota.recover(INTERVAL - 1).remaining());
		assertEquals(1, quota.recover(INTERVAL).remaining());
		quota = quota.recover(3 * INTERVAL - 1);
		assertEquals(2, quota.remaining());
		assertEquals(3, quota.recover(3 * INTERVAL).remaining());
	}

	@Test
	void fullQuotaDoesNotBankExtraReports() {
		long now = Duration.ofDays(1).toMillis();
		ReportQuota quota = new ReportQuota(0, 0).recover(now);
		assertTrue(quota.isFull());
		assertEquals(quota.remaining() - 1, quota.use().recover(now).remaining());
	}

	@Test
	void spendingDoesNotRestartRecovery() {
		ReportQuota quota = ReportQuota.full(0).recover(INTERVAL - 1).use();
		assertTrue(quota.recover(INTERVAL).isFull());
	}
}
