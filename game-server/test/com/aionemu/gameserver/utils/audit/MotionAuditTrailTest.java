package com.aionemu.gameserver.utils.audit;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.utils.audit.MotionAuditTrail.*;

public class MotionAuditTrailTest {

	/**
	 * @return The dumped lines without their leading time, which depends on the clock
	 */
	private static List<String> dump(MotionAuditTrail trail) {
		return Arrays.stream(trail.dump(0).split("\n")).skip(1).map(line -> line.replaceFirst("^  -?\\d+ ms ", "")).toList();
	}

	@Test
	public void writesEveryEventWithItsNamedValues() {
		MotionAuditTrail trail = new MotionAuditTrail();
		trail.add(new Cast(1539, 920, 433, 433, 233, 233), MotionAuditTrail.HIT_TIME_BOOSTED, 1200);
		trail.add(Movement.JUMP, 0, 1200);
		trail.add(new AutoAttack(-1, 0, 599, 599, 1, 5.26), MotionAuditTrail.MOVING | MotionAuditTrail.HIT_TIME_BOOSTED, 1200);
		trail.add(new SkillTooEarly(949, 127, 1005), 0, 1200);
		trail.add(new AutoAttackBeforeSkill(364, 1005), 0, 1200);
		trail.add(new AutoAttackTooFast(1100, 160), MotionAuditTrail.MECH, 1200);
		trail.add(new SummonAttack(1900, 300, 300, true), 0, 2000);
		assertEquals(List.of(
			"CAST: skill 1539, cast 920 ms, client hit time 433 ms, hit time 433 ms, next skill in 233 ms, next auto attack in 233 ms"
				+ " | attack speed 1200 ms, hit time boosted",
			"JUMP | attack speed 1200 ms",
			"AUTO_ATTACK: interval -1 ms, head start 0 ms, client hit time 599 ms, hit time 599 ms, animation 1, distance 5.3 m"
				+ " | attack speed 1200 ms, moving, hit time boosted",
			"SKILL_TOO_EARLY: skill 949, too early 127 ms, previous skill 1005 | attack speed 1200 ms",
			"AUTO_ATTACK_BEFORE_SKILL: too early 364 ms, last skill 1005 | attack speed 1200 ms",
			"AUTO_ATTACK_TOO_FAST: interval 1100 ms, head start 160 ms | attack speed 1200 ms, mech",
			"SUMMON_ATTACK: interval 1900 ms, client hit time 300 ms, hit time 300 ms, accepted 1 | attack speed 2000 ms"), dump(trail));
	}

	@Test
	public void keepsTheLastEventsInOrder() {
		MotionAuditTrail trail = new MotionAuditTrail();
		for (int i = 0; i < 40; i++)
			trail.add(new SkillTooEarly(i, 0, 0), 0, 1000);
		List<String> lines = dump(trail);
		assertEquals(32, lines.size());
		assertTrue(lines.getFirst().startsWith("SKILL_TOO_EARLY: skill 8,"));
		assertTrue(lines.getLast().startsWith("SKILL_TOO_EARLY: skill 39,"));
	}

	@Test
	public void dumpsAtMostOncePerInterval() {
		MotionAuditTrail trail = new MotionAuditTrail();
		trail.add(Movement.LAND, 0, 1000);
		assertNotNull(trail.dump(60_000));
		assertNull(trail.dump(60_000));
	}
}
