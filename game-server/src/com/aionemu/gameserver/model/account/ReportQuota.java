package com.aionemu.gameserver.model.account;

import java.time.Duration;

public record ReportQuota(int remaining, long lastRecovery) {

	private static final int MAX_REPORTS = 20;
	private static final long RECOVERY_MILLIS = Duration.ofMinutes(30).toMillis();

	public static ReportQuota full(long now) {
		return new ReportQuota(MAX_REPORTS, now);
	}

	public boolean isFull() {
		return remaining == MAX_REPORTS;
	}

	public ReportQuota recover(long now) {
		long intervals = (now - lastRecovery) / RECOVERY_MILLIS;
		if (intervals <= 0)
			return this;
		// Advance the clock even at the cap so unused intervals do not accumulate.
		return new ReportQuota((int) Math.min(MAX_REPORTS, remaining + intervals), lastRecovery + intervals * RECOVERY_MILLIS);
	}

	public ReportQuota use() {
		if (remaining == 0)
			throw new IllegalStateException("No reports remaining");
		return new ReportQuota(remaining - 1, lastRecovery);
	}
}
