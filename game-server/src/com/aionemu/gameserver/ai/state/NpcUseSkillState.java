package com.aionemu.gameserver.ai.state;

import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.skillengine.model.Skill;

/**
 * The NPC uses a skill. It lies on top of the state the NPC was in, which is not left: that state continues
 * when the skill is done. While it is on top it answers like the state below, so handlers and scripts see the same AI state.
 */
public final class NpcUseSkillState extends NpcState {

	/** Grace time after the cast time: the skill result must arrive within this time. */
	private static final long RESULT_GRACE_MS = 1000;

	private final int skillId;
	private final NpcState below;
	/** The cast instance that owns this temporary state, null between a manager decision and cast registration. */
	private Skill castingSkill;
	/**
	 * Epoch milliseconds until which the skill result must arrive. The constructor sets the grace time from creation, so a state that is never
	 * claimed by a cast is released by the emergency reset one second after it was pushed.
	 */
	private volatile long deadline;

	public NpcUseSkillState(int skillId, NpcState below) {
		this.skillId = skillId;
		this.below = below;
		deadline = System.currentTimeMillis() + RESULT_GRACE_MS;
	}

	/** The skill the NPC uses. */
	public int skillId() {
		return skillId;
	}

	/** The state this skill use lies on. */
	public NpcState below() {
		return below;
	}

	/** Claims an unowned state for exactly one cast instance. */
	public synchronized boolean claim(Skill skill) {
		if (castingSkill != null && castingSkill != skill)
			return false;
		castingSkill = skill;
		return true;
	}

	public synchronized Skill castingSkill() {
		return castingSkill;
	}

	public synchronized boolean isAvailableToFinish(Skill skill) {
		return castingSkill == skill;
	}

	/**
	 * Starts the result deadline of this cast: the cast time plus 1000 ms, as the original sets it when the skill is sent.
	 * Replaces the deadline the constructor set.
	 */
	public void expectResultWithin(long castDurationMs) {
		deadline = System.currentTimeMillis() + RESULT_GRACE_MS + castDurationMs;
	}

	/** Epoch milliseconds until which the skill result must arrive, see {@link #expectResultWithin}. */
	public long deadline() {
		return deadline;
	}

	/**
	 * Whether the result deadline has passed. The emergency reset of the original runs on every timer and action and releases a skill state
	 * whose deadline is over.
	 */
	public boolean isOverdue(long now) {
		return now > deadline;
	}

	@Override
	public AIState aiState() {
		return below.aiState();
	}

	@Override
	public boolean isTemporary() {
		return true;
	}

	/** Entering the skill use: only logged. */
	@Override
	public void onEnter(NpcAI ai) {
		if (ai.isLogging())
			AILogger.info(ai, "skill use state entered, skill " + skillId);
	}

	/** Leaving the skill use: only logged, the state below is not left. */
	@Override
	public void onExit(NpcAI ai) {
		if (ai.isLogging())
			AILogger.info(ai, "skill use state left, skill " + skillId);
	}

	@Override
	public boolean isDestinationReached(NpcAI ai) {
		return below.isDestinationReached(ai);
	}

	@Override
	public void onTargetReached(NpcAI ai) {
		below.onTargetReached(ai);
	}

	@Override
	public void onTargetTooFar(NpcAI ai) {
		below.onTargetTooFar(ai);
	}

	@Override
	public void think(NpcAI ai) {
		below.think(ai);
	}
}
