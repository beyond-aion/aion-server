package com.aionemu.gameserver.controllers.attack;

import java.util.EnumMap;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

public final class CounterSkillWindows {

	private static final int DURATION_MILLIS = 5000;

	private final LongSupplier clock;
	private final EnumMap<AttackStatus, Long> deadlines = new EnumMap<>(AttackStatus.class);

	public CounterSkillWindows() {
		this(() -> TimeUnit.NANOSECONDS.toMillis(System.nanoTime()));
	}

	CounterSkillWindows(LongSupplier clock) {
		this.clock = clock;
	}

	public synchronized void open(AttackStatus status) {
		if (!status.isCounterSkill())
			throw new IllegalArgumentException("Invalid counter skill status " + status);
		deadlines.put(AttackStatus.getBaseStatus(status), clock.getAsLong() + DURATION_MILLIS);
	}

	public boolean allows(Set<AttackStatus> statuses) {
		if (statuses.isEmpty())
			return true;
		synchronized (this) {
			long now = clock.getAsLong();
			for (AttackStatus status : statuses) {
				Long deadline = deadlines.get(status);
				if (deadline != null && now < deadline)
					return true;
			}
			return false;
		}
	}
}
