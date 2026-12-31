package com.aionemu.gameserver.utils.audit;

/**
 * The last events of a player that the motion gates check, kept to explain an audit entry afterwards: what came before it, when, and which gate
 * each step set.
 */
public class MotionAuditTrail {

	/**
	 * One step of the trail. An event is written into a dump only when an audit entry is logged, so it keeps its values as they are and formats
	 * them then.
	 */
	public sealed interface Event {

		String name();

		default void describe(Values values) {
		}
	}

	/** A skill cast ended and set the gates */
	public record Cast(int skillId, int castMillis, int clientHitTime, int hitTime, long nextSkillInMillis, long nextAutoAttackInMillis)
		implements Event {

		@Override
		public String name() {
			return "CAST";
		}

		@Override
		public void describe(Values values) {
			values.add("skill", skillId).ms("cast", castMillis).ms("client hit time", clientHitTime).ms("hit time", hitTime)
				.ms("next skill in", nextSkillInMillis).ms("next auto attack in", nextAutoAttackInMillis);
		}
	}

	public record SkillTooEarly(int skillId, long tooEarlyMillis, int previousSkillId) implements Event {

		@Override
		public String name() {
			return "SKILL_TOO_EARLY";
		}

		@Override
		public void describe(Values values) {
			values.add("skill", skillId).ms("too early", tooEarlyMillis).add("previous skill", previousSkillId);
		}
	}

	/**
	 * An auto attack went through
	 *
	 * @param intervalMillis
	 *          Time since the previous auto attack, -1 for the first one
	 * @param animation
	 *          The number of the attack animation the client says it played, or 0 if unknown
	 */
	public record AutoAttack(long intervalMillis, long headStartMillis, int clientHitTime, int hitTime, int animation, double distance)
		implements Event {

		@Override
		public String name() {
			return "AUTO_ATTACK";
		}

		@Override
		public void describe(Values values) {
			values.ms("interval", intervalMillis).ms("head start", headStartMillis).ms("client hit time", clientHitTime).ms("hit time", hitTime)
				.add("animation", animation).meters("distance", distance);
		}
	}

	/** An auto attack arrived before the animation of the last skill allowed it */
	public record AutoAttackBeforeSkill(long tooEarlyMillis, int lastSkillId) implements Event {

		@Override
		public String name() {
			return "AUTO_ATTACK_BEFORE_SKILL";
		}

		@Override
		public void describe(Values values) {
			values.ms("too early", tooEarlyMillis).add("last skill", lastSkillId);
		}
	}

	public record AutoAttackTooFast(long intervalMillis, long headStartMillis) implements Event {

		@Override
		public String name() {
			return "AUTO_ATTACK_TOO_FAST";
		}

		@Override
		public void describe(Values values) {
			values.ms("interval", intervalMillis).ms("head start", headStartMillis);
		}
	}

	/**
	 * @param hitTime
	 *          The hit time the damage was scheduled with, or 0 if the attack was dropped
	 */
	public record SummonAttack(long intervalMillis, int clientHitTime, int hitTime, boolean accepted) implements Event {

		@Override
		public String name() {
			return "SUMMON_ATTACK";
		}

		@Override
		public void describe(Values values) {
			values.ms("interval", intervalMillis).ms("client hit time", clientHitTime).ms("hit time", hitTime).add("accepted", accepted ? 1 : 0);
		}
	}

	/** A jump, or a landing from a jump or a fall, as far as the movement packets tell. Constants, so recording them allocates nothing. */
	public enum Movement implements Event {
		JUMP,
		LAND
	}

	/**
	 * Writes the values of an event as "name value unit", separated by commas
	 */
	public static final class Values {

		private final StringBuilder sb;
		private boolean first = true;

		private Values(StringBuilder sb) {
			this.sb = sb;
		}

		Values add(String name, long value) {
			name(name).append(value);
			return this;
		}

		Values ms(String name, long millis) {
			name(name).append(millis).append(" ms");
			return this;
		}

		Values meters(String name, double meters) {
			name(name).append(Math.round(meters * 10) / 10f).append(" m");
			return this;
		}

		private StringBuilder name(String name) {
			sb.append(first ? ": " : ", ").append(name).append(' ');
			first = false;
			return sb;
		}
	}

	/** Bits of the flags field */
	public static final int MOVING = 1, MECH = 2, HIT_TIME_BOOSTED = 4;

	private static final int SIZE = 32;

	private final Event[] events = new Event[SIZE];
	private final long[] times = new long[SIZE];
	private final int[] attackSpeeds = new int[SIZE];
	private final byte[] flags = new byte[SIZE];
	private int next;
	private int count;
	private long lastDumpMillis;
	private long lastJumpMillis;
	private long lastLandMillis;

	public synchronized void add(Event event, int flags, int attackSpeed) {
		long now = System.currentTimeMillis();
		events[next] = event;
		times[next] = now;
		attackSpeeds[next] = attackSpeed;
		this.flags[next] = (byte) flags;
		if (event == Movement.JUMP)
			lastJumpMillis = now;
		else if (event == Movement.LAND)
			lastLandMillis = now;
		next = (next + 1) % SIZE;
		if (count < SIZE)
			count++;
	}

	/**
	 * @return The events from the oldest to the newest, one per line, with times relative to now, or null if the last dump was less than
	 *         minIntervalMillis ago
	 */
	public synchronized String dump(long minIntervalMillis) {
		long now = System.currentTimeMillis();
		if (now - lastDumpMillis < minIntervalMillis)
			return null;
		lastDumpMillis = now;
		StringBuilder sb = new StringBuilder();
		for (int n = 0; n < count; n++) {
			int slot = (next - count + n + SIZE) % SIZE;
			sb.append("\n  ").append(times[slot] - now).append(" ms ").append(events[slot].name());
			events[slot].describe(new Values(sb));
			sb.append(" | attack speed ").append(attackSpeeds[slot]).append(" ms");
			if ((flags[slot] & MOVING) != 0)
				sb.append(", moving");
			if ((flags[slot] & MECH) != 0)
				sb.append(", mech");
			if ((flags[slot] & HIT_TIME_BOOSTED) != 0)
				sb.append(", hit time boosted");
		}
		return sb.toString();
	}

	/**
	 * @return How long ago the player jumped and landed, if within the given time, or null
	 */
	public synchronized String describeRecentJump(long withinMillis) {
		long now = System.currentTimeMillis();
		if (now - lastJumpMillis > withinMillis)
			return null;
		return "jumped " + (now - lastJumpMillis) + " ms" + (lastLandMillis >= lastJumpMillis ? " and landed " + (now - lastLandMillis) + " ms" : "") + " before";
	}
}
