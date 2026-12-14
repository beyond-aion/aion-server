package com.aionemu.gameserver.services.player;

import java.time.Duration;
import java.util.LinkedHashMap;

import com.aionemu.gameserver.model.account.ReportQuota;

public class PlayerReportHistory {

	public enum Result {
		ACCEPTED, DUPLICATE, EXHAUSTED
	}

	private static final long REPORT_INTERVAL_MILLIS = Duration.ofMinutes(30).toMillis();

	// Key quotas by ID because each login creates a new Account.
	private static final LinkedHashMap<Integer, ReportQuota> quotas = new LinkedHashMap<>();
	private static final LinkedHashMap<ReportKey, Long> lastReports = new LinkedHashMap<>();

	private final int accountId;
	private final long loginTime = System.currentTimeMillis();

	public PlayerReportHistory(int accountId) {
		this.accountId = accountId;
	}

	public int getRemaining() {
		synchronized (quotas) {
			return currentQuota(System.currentTimeMillis()).remaining();
		}
	}

	public Result submit(int targetId, String reporterIp) {
		synchronized (quotas) {
			long now = System.currentTimeMillis();
			ReportQuota quota = currentQuota(now);
			if (quota.remaining() == 0)
				return Result.EXHAUSTED;

			ReportKey account = new ReportKey(accountId, targetId);
			ReportKey ip = new ReportKey(reporterIp, targetId);
			if (lastReports.containsKey(account) || lastReports.containsKey(ip))
				return Result.DUPLICATE;

			quotas.putLast(accountId, quota.use());
			lastReports.put(account, now);
			lastReports.put(ip, now);
			return Result.ACCEPTED;
		}
	}

	private ReportQuota currentQuota(long now) {
		// Both maps keep the oldest reports first for cleanup.
		while (!lastReports.isEmpty() && now - lastReports.firstEntry().getValue() > REPORT_INTERVAL_MILLIS)
			lastReports.pollFirstEntry();
		while (!quotas.isEmpty() && quotas.firstEntry().getValue().recover(now).isFull())
			quotas.pollFirstEntry();

		ReportQuota quota = quotas.get(accountId);
		return (quota == null ? ReportQuota.full(loginTime) : quota).recover(now);
	}

	private record ReportKey(Object source, int targetId) {}
}
