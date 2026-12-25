package com.aionemu.gameserver.ai;

import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.ai.manager.AttackManager;
import com.aionemu.gameserver.controllers.attack.AggroTarget;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.skillengine.effect.AbnormalState;

/** Chooses when a fighting NPC may take its next attack action. The existing attack managers still perform the action. */
final class NpcAttackDecision {

	private final NpcAI ai;

	NpcAttackDecision(NpcAI ai) {
		this.ai = ai;
	}

	private NpcWorkQueue workQueue() {
		return ai.getWorkQueue();
	}

	/** Requests one combat decision; repeated requests share a wake-up. */
	void request() {
		if (!isFighting())
			return;
		workQueue().schedule(NpcTimer.COMBAT_DECISION, earliestActionTime(), this::decideAndReplan);
	}

	/** Requests one combat decision, but not before the given time and not before the skill animation ends. */
	void requestNotBefore(long time) {
		if (!isFighting())
			return;
		workQueue().schedule(NpcTimer.COMBAT_DECISION, Math.max(time, animationEndTime()), this::decideAndReplan);
	}

	/** Cancels the planned combat decision and the deferred target change. */
	void cancel() {
		workQueue().cancel(NpcTimer.COMBAT_DECISION);
		workQueue().cancel(NpcTimer.TARGET_CHANGE);
	}

	/**
	 * Replaces the deferred target change. At the given time its action runs and then a fresh combat decision is requested, because the decision
	 * was skipped while the change was pending.
	 */
	void deferTargetChange(long time, Runnable action) {
		if (!isFighting())
			return;
		workQueue().schedule(NpcTimer.TARGET_CHANGE, time, () -> {
			try {
				action.run();
			} finally {
				request();
			}
		});
	}

	/** Cancels the deferred target change and requests a combat decision, which may have been skipped while the change was pending. */
	void cancelTargetChange() {
		workQueue().cancel(NpcTimer.TARGET_CHANGE);
		request();
	}

	/** Schedule state for admin output: whether a combat decision is planned and when, and whether a target change is pending. */
	String describe() {
		boolean wakePlanned = workQueue().isPending(NpcTimer.COMBAT_DECISION);
		return "wakePlanned=" + wakePlanned + (wakePlanned ? " in " + (workQueue().dueTime(NpcTimer.COMBAT_DECISION) - System.currentTimeMillis()) + " ms" : "")
			+ ", targetChangePending=" + workQueue().isPending(NpcTimer.TARGET_CHANGE);
	}

	private void decideAndReplan() {
		if (decide())
			request();
	}

	/** @return the earliest time, in epoch milliseconds, at which the NPC may act */
	private long earliestActionTime() {
		Npc npc = ai.getOwner();
		long now = System.currentTimeMillis();
		long attackReadyAt = now + npc.getGameStats().getNextAttackInterval();
		return Math.max(attackReadyAt, animationEndTime());
	}

	/** @return the time, in epoch milliseconds, until which the NPC's current skill animation keeps it from acting */
	private long animationEndTime() {
		return Math.max(ai.getOwner().getGameStats().getAnimationEnd(), ai.getOwner().getGameStats().getAutoAttackAnimationEnd());
	}

	/** @return true while this NPC is alive, spawned and fighting */
	private boolean isFighting() {
		Npc npc = ai.getOwner();
		return npc.isSpawned() && !npc.isDead() && ai.isInState(AIState.FIGHT) && ai.isCombatActive();
	}

	/** @return true if the action is still waiting for its cooldown or animation */
	private boolean decide() {
		ai.releaseOverdueSkillUse();
		if (workQueue().isPending(NpcTimer.TARGET_CHANGE))
			return false; // the deferred target change decides first and requests the next decision itself
		if (!isFighting())
			return false;
		if (ai.getOwner().getEffectController().isInAnyAbnormalStateOrPending(ai.getOwner().getCantAttackState()))
			return false; // the effect's end callback requests a fresh decision after all overlapping restrictions end
		if (workQueue().isPending(NpcTimer.RESTRICTION_RECOVERY))
			return false; // the pause after a restriction ended; its timer requests the next decision
		if (workQueue().isPending(NpcTimer.FIGHT_START_PAUSE))
			return false; // the pause before the first combat action; its timer requests the next decision
		if (ai.getSubState() != AISubState.NONE || ai.isUsingSkill() || ai.getOwner().isCasting())
			return false;
		if (ai.pendingGiveUp() != null) {
			if (workQueue().isPending(NpcTimer.STEP_END)) {
				// the end of the running step runs the pending give-up; this decision follows only if the step is cut short
				ai.wakeAfterRunningAction();
				return false;
			}
			if (AttackManager.runDeferredGiveUp(ai) || ai.pendingGiveUp() != null)
				return false; // the give-up ran, or it waits for the end of an animation
		}
		long now = System.currentTimeMillis();
		if (animationEndTime() > now || ai.getOwner().getGameStats().getAttackCooldownRemaining() > 0)
			return true;
		if (!ai.canThink())
			return false;
		if (!(ai.getOwner().getChaseTarget() instanceof Creature target) || target.isDead() || !target.isSpawned()) {
			Creature replacement = ai.getOwner().getAggroList().getTarget(AggroTarget.MOST_HATED);
			if (replacement != null && !replacement.isDead() && replacement.isSpawned())
				ai.onCreatureEvent(AIEventType.TARGET_CHANGED, replacement);
			else
				ai.giveUpInvalidTarget();
		} else {
			AttackManager.executeAttackIntention(ai, ai.chooseAttackIntention());
		}
		return false;
	}
}
