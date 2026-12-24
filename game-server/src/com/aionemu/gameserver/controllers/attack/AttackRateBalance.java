package com.aionemu.gameserver.controllers.attack;

/**
 * Holds a client to the attack speed of what it attacks with, on average: every attack that arrives earlier than the attack speed allows adds
 * the difference to a running head start, one that arrives later takes it back down, and an attack is to be dropped once the head start passes
 * {@link #MAX_HEAD_START_MILLIS}. The network can only delay a packet, so one held up makes its own interval long and the next one, sent on time,
 * short by as much. Lateness is therefore banked as a negative head start, which the early packet behind it spends, and a single delayed packet
 * costs an honest client an attack only if it was held up by more than the bank plus the head start allow.
 * <p>
 * The bank is capped at {@link #LATENESS_BANK_PERCENT} of an interval. A larger one would let a client hold one attack back after a pause and
 * fire it right behind the next, two hits at once, while lateness spent within one interval is all a delayed packet needs. The bank only fills
 * while a client is slower than the dead band allows, so it cannot raise the long-run rate: what a client gains after a pause it lost while
 * pausing.
 * <p>
 * {@link #ALLOWED_OVERSPEED_PERCENT} is the dead band in which rounding lives, since a client that is at most that much faster than its attack
 * speed never raises the head start at all, which makes it the most a modified client can gain without being dropped. And a drop spends one
 * interval of the head start, so a client that never slows down stays at a stable, readable head start instead of one that grows with every
 * packet.
 */
public class AttackRateBalance {

	/** A client may be this much faster than its attack speed without raising the head start; covers rounding and packet jitter */
	private static final int ALLOWED_OVERSPEED_PERCENT = 1;
	/** How much earlier than its attack speed a client may run in total before its attacks are dropped */
	static final int MAX_HEAD_START_MILLIS = 150;
	/**
	 * How much lateness, in percent of the interval, a client may bank for the attacks behind it. Half an interval lets a packet be held up by
	 * half the attack speed plus {@link #MAX_HEAD_START_MILLIS}, more than a lost segment usually waits for its retransmission.
	 */
	static final int LATENESS_BANK_PERCENT = 50;

	/**
	 * When the last attack whose rate was checked arrived, accepted or not. Measuring from the accepted one only would hand a client that alternates
	 * a fast packet with a dropped one a full interval of credit every time, which is exactly the pattern a raised attack rate produces.
	 */
	private long lastSeenMillis;
	private int lastAttackSpeed;
	private long headStartMillis;
	private long checkedHeadStartMillis;

	/**
	 * @return Milliseconds since the previous attack that passed through here, or -1 for the first one. Every attack that reaches
	 *         {@link #tryAccept(long, int)} has to pass through here, also if it is dropped there.
	 */
	public long takeInterval(long nowMillis) {
		long interval = lastSeenMillis == 0 ? -1 : nowMillis - lastSeenMillis;
		lastSeenMillis = nowMillis;
		return interval;
	}

	/**
	 * @return The interval the client is expected to keep. Right after the attack speed changed, by a buff running out or a weapon swap, the client
	 *         may still keep its old pace, so the faster of the two is used.
	 */
	private int expectedInterval(int attackSpeed) {
		return lastAttackSpeed == 0 ? attackSpeed : Math.min(attackSpeed, lastAttackSpeed);
	}

	/**
	 * @return The head start this attack leaves behind: how much earlier than the allowed interval it came, on top of what earlier attacks left.
	 *         A negative value is banked lateness. The first attack has nothing to be early or late against.
	 */
	private long headStartAfter(long interval, int expectedInterval) {
		if (interval < 0)
			return 0;
		int shortestAllowedInterval = expectedInterval - expectedInterval * ALLOWED_OVERSPEED_PERCENT / 100;
		long maxBank = (long) expectedInterval * LATENESS_BANK_PERCENT / 100;
		return Math.max(-maxBank, headStartMillis + shortestAllowedInterval - interval);
	}

	/**
	 * Accepts the attack if the head start it leaves stays within {@link #MAX_HEAD_START_MILLIS}. A dropped attack spends one interval of the head
	 * start: a client that never slows down stays blocked, which is the point, but at a stable value instead of one that grows with every packet.
	 * A drop never banks lateness, or a client could earn a bank by sending attacks it knows will be dropped.
	 *
	 * @param interval
	 *          From {@link #takeInterval(long)}
	 * @return True if the attack may go through
	 */
	public boolean tryAccept(long interval, int attackSpeed) {
		int expectedInterval = expectedInterval(attackSpeed);
		long headStart = headStartAfter(interval, expectedInterval);
		checkedHeadStartMillis = headStart;
		if (headStart > MAX_HEAD_START_MILLIS) {
			headStartMillis = Math.clamp(headStart - expectedInterval, 0, MAX_HEAD_START_MILLIS);
			return false;
		}
		headStartMillis = headStart;
		lastAttackSpeed = attackSpeed;
		return true;
	}

	/**
	 * @return The head start the last checked attack would have left, before a drop spent any of it, negative if lateness is banked
	 */
	public long getCheckedHeadStartMillis() {
		return checkedHeadStartMillis;
	}

	/**
	 * @return The attack speed at the last accepted attack, or 0 if there was none
	 */
	public int getLastAttackSpeed() {
		return lastAttackSpeed;
	}

	public void reset() {
		lastSeenMillis = 0;
		lastAttackSpeed = 0;
		headStartMillis = 0;
		checkedHeadStartMillis = 0;
	}
}
