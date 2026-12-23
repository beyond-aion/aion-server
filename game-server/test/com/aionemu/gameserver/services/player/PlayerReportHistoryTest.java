package com.aionemu.gameserver.services.player;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.model.account.Account;
import com.aionemu.gameserver.model.account.ReportQuota;
import com.aionemu.gameserver.services.player.PlayerReportHistory.Result;

class PlayerReportHistoryTest {

	private static final int LIMIT = ReportQuota.full(0).remaining();

	@Test
	void reconnectingWithANewIpKeepsTheAccountBalanceAndHistory() {
		PlayerReportHistory initial = new Account(1).getReportHistory();
		assertEquals(Result.ACCEPTED, initial.submit(100, "192.0.2.1"));

		PlayerReportHistory reconnected = new Account(1).getReportHistory();
		assertEquals(LIMIT - 1, reconnected.getRemaining());
		assertEquals(Result.DUPLICATE, reconnected.submit(100, "192.0.2.2"));
		assertEquals(Result.ACCEPTED, reconnected.submit(101, "192.0.2.2"));
		assertEquals(LIMIT - 2, initial.getRemaining());
	}

	@Test
	void sharedIpBlocksOnlyTheSameTargetAndDoesNotSpendAnotherAccountsQuota() {
		PlayerReportHistory first = new Account(2).getReportHistory();
		PlayerReportHistory second = new Account(3).getReportHistory();
		assertEquals(Result.ACCEPTED, first.submit(102, "192.0.2.3"));
		assertEquals(Result.DUPLICATE, second.submit(102, "192.0.2.3"));
		assertEquals(LIMIT, second.getRemaining());
		assertEquals(Result.ACCEPTED, second.submit(103, "192.0.2.3"));
		assertEquals(LIMIT - 1, first.getRemaining());
	}

	@Test
	void exhaustedQuotaSurvivesRelog() {
		PlayerReportHistory reports = new Account(4).getReportHistory();
		for (int target = 1; target <= LIMIT; target++)
			assertEquals(Result.ACCEPTED, reports.submit(target, "192.0.2.4"));

		PlayerReportHistory reconnected = new Account(4).getReportHistory();
		assertEquals(0, reconnected.getRemaining());
		assertEquals(Result.EXHAUSTED, reconnected.submit(LIMIT + 1, "192.0.2.5"));
	}

	@Test
	void onlyOneConcurrentReportFromTheSameIpIsAccepted() throws Exception {
		PlayerReportHistory a = new Account(5).getReportHistory();
		PlayerReportHistory b = new Account(6).getReportHistory();
		CountDownLatch start = new CountDownLatch(1);
		try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
			var first = executor.submit(() -> {
				start.await();
				return a.submit(104, "192.0.2.6");
			});
			var second = executor.submit(() -> {
				start.await();
				return b.submit(104, "192.0.2.6");
			});
			start.countDown();
			assertNotEquals(first.get(), second.get());
			assertEquals(2 * LIMIT - 1, a.getRemaining() + b.getRemaining());
		}
	}
}
