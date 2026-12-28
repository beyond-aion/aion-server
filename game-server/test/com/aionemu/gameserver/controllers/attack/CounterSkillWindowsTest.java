package com.aionemu.gameserver.controllers.attack;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.dataholders.loadingutils.adapters.CounterSkillAdapter;

class CounterSkillWindowsTest {

	private final AtomicLong now = new AtomicLong();
	private final CounterSkillWindows windows = new CounterSkillWindows(now::get);

	@Test
	void expiresExactlyFiveSecondsAfterDefense() {
		Set<AttackStatus> block = Set.of(AttackStatus.BLOCK);
		assertTrue(windows.allows(Set.of()));
		assertFalse(windows.allows(block));
		windows.open(AttackStatus.CRITICAL_BLOCK);
		assertTrue(windows.allows(block));
		now.set(4999);
		assertTrue(windows.allows(block));
		now.set(5000);
		assertFalse(windows.allows(block));
	}

	@Test
	void refreshesOnlyTheMatchingDefense() {
		windows.open(AttackStatus.DODGE);
		windows.open(AttackStatus.PARRY);
		now.set(3000);
		windows.open(AttackStatus.PARRY);
		now.set(5000);
		assertFalse(windows.allows(Set.of(AttackStatus.DODGE)));
		assertTrue(windows.allows(Set.of(AttackStatus.PARRY)));
		now.set(8000);
		assertFalse(windows.allows(Set.of(AttackStatus.PARRY)));
	}

	@Test
	void eitherListedDefenseAllowsTheSkill() {
		Set<AttackStatus> statuses = new CounterSkillAdapter().unmarshal("BLOCK,RESIST");
		windows.open(AttackStatus.PARRY);
		assertFalse(windows.allows(statuses));
		windows.open(AttackStatus.RESIST);
		assertTrue(windows.allows(statuses));
		now.set(5000);
		assertFalse(windows.allows(statuses));
		windows.open(AttackStatus.BLOCK);
		assertTrue(windows.allows(statuses));
	}
}
