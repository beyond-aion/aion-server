package com.aionemu.gameserver.ai;

import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.ai.handler.*;
import com.aionemu.gameserver.ai.manager.AttackManager;
import com.aionemu.gameserver.ai.poll.AIQuestion;
import com.aionemu.gameserver.ai.state.NpcFleeState;
import com.aionemu.gameserver.ai.state.NpcState;
import com.aionemu.gameserver.ai.state.NpcStateStack;
import com.aionemu.gameserver.ai.state.NpcUseSkillState;
import com.aionemu.gameserver.configs.main.AIConfig;
import com.aionemu.gameserver.configs.main.SiegeConfig;
import com.aionemu.gameserver.controllers.attack.AggroList;
import com.aionemu.gameserver.controllers.attack.AggroTarget;
import com.aionemu.gameserver.controllers.effect.EffectController;
import com.aionemu.gameserver.controllers.movement.NpcMoveController;
import com.aionemu.gameserver.model.Race;
import com.aionemu.gameserver.model.TribeClass;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.siege.SiegeNpc;
import com.aionemu.gameserver.model.skill.NpcSkillList;
import com.aionemu.gameserver.model.stats.container.NpcLifeStats;
import com.aionemu.gameserver.model.templates.npc.NpcTemplate;
import com.aionemu.gameserver.model.templates.spawns.SpawnTemplate;
import com.aionemu.gameserver.services.NpcShoutsService;
import com.aionemu.gameserver.services.SiegeService;
import com.aionemu.gameserver.skillengine.effect.AbnormalState;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.skillengine.model.Skill;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.world.WorldType;
import com.aionemu.gameserver.world.knownlist.KnownList;

/**
 * @author ATracer
 */
public abstract class NpcAI extends AITemplate<Npc> {
	private static final Logger log = LoggerFactory.getLogger(NpcAI.class);
	/** Milliseconds after the end of the running step at which a decision checks a hidden chase target again, in case the step was cut short and its end never comes. */
	static final long HIDDEN_TARGET_STEP_END_MARGIN_MS = 50;

	private static final EnumSet<Race> apRewardingRaces = EnumSet.of(Race.ASMODIANS, Race.DARK, Race.DRAGON, Race.DRAGONET, Race.DRAKAN, Race.ELYOS,
			Race.GCHIEF_DARK, Race.GCHIEF_DRAGON, Race.GCHIEF_LIGHT, Race.GHENCHMAN_DARK, Race.GHENCHMAN_LIGHT, Race.LIGHT, Race.LIZARDMAN, Race.NAGA,
			Race.SIEGEDRAKAN);
	private final NpcAttackDecision attackDecision;
	private final NpcStateStack states;
	/** The top state of the stack, kept for reading without the lock. Written under the AI lock whenever the stack changes. */
	private volatile NpcState activeState;
	/** The map region of the NPC is inactive (substate FREEZE). Unlike a state detail it survives state changes. */
	private volatile boolean frozen;
	/** True from the moment the NPC gave up and walks home until it is home again or fights again. */
	private volatile boolean returningHome;
	/** Current bounded return-home attempt, or null when the NPC is not returning. */
	private volatile NpcReturnTrip returnTrip;
	/**
	 * The trip whose arrival at home the running BACK_HOME dispatch completes, or null. Set and read only inside the work queue: the dispatch sets it in a
	 * work queue action and handles BACK_HOME inline there, so no other event of this NPC can see it.
	 */
	private NpcReturnTrip returnTripCompletionContext;
	/** Combat callbacks are ignored from teardown until the next completed spawn. */
	private volatile boolean combatLifecycleActive;
	/** True only during despawn/death teardown; false initially to permit pre-spawn scripts. */
	private volatile boolean combatTeardown;
	/** Monotonic lifecycle token for delayed work across despawn/death and respawn of this AI. */
	private volatile long lifecycleGeneration;
	/** The creature whose AttackSlots entry is currently owned by this NPC. */
	private volatile Creature attackSlotTarget;
	/** Movement-restricting effects (root, stun, ...) that hit the NPC on its way home. When one ends at home, the NPC fights its effector again. */
	private final Set<Effect> returnRestrictingEffects = ConcurrentHashMap.newKeySet();
	/** The target of a kept flight time, see {@link #keepFleeTime}; null when none is kept. */
	private Creature fleeTimeTarget;
	/** The remaining flight time kept for {@link #fleeTimeTarget}, in milliseconds; -1 when none is kept. */
	private long fleeTimeRemainingMs = -1;
	/**
	 * The chase target that went out of sight during the fight, or null. Its give-up waits for the end of the running step, see
	 * {@link AttackManager#giveUpHiddenTarget}. Guarded by this.
	 */
	private Creature hiddenTarget;

	public NpcAI(Npc owner) {
		super(owner);
		states = new NpcStateStack(NpcState.forAiState(AIState.CREATED));
		activeState = states.top();
		attackDecision = new NpcAttackDecision(this);
	}

	/** @return the per-NPC pending work and scheduler */
	public NpcWorkQueue getWorkQueue() {
		return getOwner().getWorkQueue();
	}

	/** Lifecycle events are executed before the caller continues, every other event is queued in arrival order on the NPC's work queue. */
	@Override
	protected void serialize(AIEventType event, Runnable action) {
		if (isLifecycleEvent(event))
			getWorkQueue().runNow(() -> {
				releaseOverdueSkillUse();
				action.run();
			});
		else
			getWorkQueue().run(() -> {
				releaseOverdueSkillUse();
				action.run();
			});
	}

	private static boolean isLifecycleEvent(AIEventType event) {
		return switch (event) {
			case BEFORE_SPAWNED, SPAWNED, DESPAWNED, DIED -> true;
			default -> false;
		};
	}

	/** The active state: the top of the state stack. */
	public NpcState activeState() {
		return activeState;
	}

	/**
	 * The AI state of an NPC is the category of its active state; it is not stored separately.
	 */
	@Override
	public AIState getState() {
		NpcState state = activeState;
		return state == null ? AIState.CREATED : state.aiState();
	}

	/**
	 * The state that keeps the substate detail: the top state that is not temporary. A running skill use lies on top of it and does not hide or
	 * swallow the detail.
	 *
	 * @return the base state, or null if there is no active state
	 */
	private NpcState baseState() {
		NpcState state = activeState;
		while (state != null && state.isTemporary())
			state = state.below();
		return state;
	}

	/**
	 * FREEZE while the map region is inactive, otherwise the detail of the base state. A state change resets the detail, because the new state
	 * starts without detail.
	 */
	@Override
	public AISubState getSubState() {
		if (frozen)
			return AISubState.FREEZE;
		NpcState state = baseState();
		return state == null ? AISubState.NONE : state.detail();
	}

	/**
	 * Changes the substate like {@link AbstractAI#setSubStateIfNot}. FREEZE is stored as the flag of this AI; any other substate, including NONE, is
	 * stored as the detail of the base state and ends FREEZE, as the single substate field did before.
	 *
	 * @return false if the NPC already has this substate
	 */
	@Override
	public synchronized boolean setSubStateIfNot(AISubState newSubState) {
		AISubState currentSubState = getSubState();
		if (currentSubState == newSubState) {
			if (isLogging()) {
				AILogger.info(this, "Can't change substate to " + newSubState + " from " + currentSubState);
			}
			return false;
		}
		if (isLogging()) {
			AILogger.info(this, "Setting AI substate to " + newSubState);
		}
		if (newSubState == AISubState.FREEZE) {
			frozen = true;
			return true;
		}
		frozen = false;
		NpcState state = baseState();
		if (state != null)
			state.setDetail(newSubState);
		return true;
	}

	/**
	 * Whether the NPC walks home after giving up and has not fought again since.
	 */
	public boolean isReturningHome() {
		return returningHome && !isInState(AIState.FIGHT);
	}

	public synchronized void setReturningHome(boolean returningHome) {
		this.returningHome = returningHome;
		if (!returningHome)
			clearReturnTrip();
	}

	/** Ends the current return trip and cancels its deadline. Only the deadline of this trip is cancelled: a trip that begins later plans its own deadline. */
	private void clearReturnTrip() {
		if (returnTrip == null)
			return;
		returnTrip = null;
		getWorkQueue().cancel(NpcTimer.RETURN_DEADLINE);
	}

	/** Starts a bounded return attempt or returns the same attempt when movement is being restarted. */
	public synchronized NpcReturnTrip beginReturnTrip(long timeoutMs) {
		if (!isInState(AIState.RETURNING) || combatTeardown || !combatLifecycleActive || !getOwner().isSpawned() || isDead())
			return null;
		if (returningHome && returnTrip != null)
			return returnTrip;
		returningHome = true;
		returnTrip = new NpcReturnTrip(System.currentTimeMillis() + timeoutMs);
		return returnTrip;
	}

	public NpcReturnTrip currentReturnTrip() {
		return returnTrip;
	}

	/** Reads the current trip without claiming it; callback gates use its identity to reject stale timers. */
	public boolean isCurrentReturnTrip(NpcReturnTrip trip) {
		return trip != null && returnTrip == trip && returningHome && isInState(AIState.RETURNING)
			&& !combatTeardown && combatLifecycleActive && getOwner().isSpawned() && !isDead();
	}

	/** Claims one return-goal fallback, optionally requiring the trip's lifetime deadline to have elapsed. */
	public boolean claimReturnFallback(NpcReturnTrip trip, boolean requireElapsedDeadline) {
		return isCurrentReturnTrip(trip) && (!requireElapsedDeadline || System.currentTimeMillis() >= trip.deadlineAt())
			&& trip.claimTimeout() && isCurrentReturnTrip(trip);
	}

	/** Claims a route-point return and changes to WALK_PATH atomically; later combat transitions invalidate its delayed movement work. */
	public synchronized boolean claimReturnTripRouteCompletion(NpcReturnTrip trip) {
		if (!isCurrentReturnTrip(trip) || !trip.claimCompletion())
			return false;
		returningHome = false;
		clearReturnTrip();
		if (!setStateIfNot(AIState.WALKING))
			return false;
		getWorkQueue().cancelActionTimers();
		return setSubStateIfNot(AISubState.WALK_PATH);
	}

	/** Claims exact spawn arrival, commits IDLE, then dispatches the ordinary BACK_HOME event with this trip's context; runs in the work queue so the trip context is set on the thread that handles the event. */
	public boolean dispatchReturnTripBackHome(NpcReturnTrip trip) {
		synchronized (this) {
			if (!isCurrentReturnTrip(trip) || !trip.claimCompletion())
				return false;
			returningHome = false;
			clearReturnTrip();
			if (!setStateIfNot(AIState.IDLE))
				return false;
		}
		getWorkQueue().run(() -> {
			NpcReturnTrip previous = returnTripCompletionContext;
			returnTripCompletionContext = trip;
			try {
				onGeneralEvent(AIEventType.BACK_HOME); // runs inline: this action owns the work queue
			} finally {
				returnTripCompletionContext = previous;
			}
		});
		return true;
	}

	/** Returns and consumes the trip context for the synchronous BACK_HOME handler dispatch. */
	public boolean hasReturnTripCompletionContext() {
		return returnTripCompletionContext != null;
	}

	public NpcReturnTrip consumeReturnTripCompletionContext() {
		NpcReturnTrip trip = returnTripCompletionContext;
		return trip != null && trip.consumeCompletionContext() ? trip : null;
	}

	/** Reserves the attack slot on the current combat target when entering FIGHT. */
	public synchronized boolean reserveAttackSlotFor(Creature target) {
		if (!isInState(AIState.FIGHT) || combatTeardown || !getOwner().isSpawned() || isDead())
			return false;
		transferAttackSlotLocked(target);
		return true;
	}

	/** Releases the actual reservation owner, even if the shown or combat target has since changed. */
	public synchronized Creature releaseAttackSlot() {
		Creature target = attackSlotTarget;
		attackSlotTarget = null;
		if (target != null)
			target.getAttackSlots().release(getOwner().getObjectId());
		return target;
	}

	/**
	 * Commits a combat target only while the expected combat, chase, and shown targets are still current. The new reservation is acquired before the
	 * old one is released, and no shown-target mutation is performed here.
	 */
	public synchronized boolean commitCombatTargetChange(Creature expectedCombatTarget, VisibleObject expectedChaseTarget,
		VisibleObject expectedShownTarget, Creature newCombatTarget) {
		return commitCombatTargetChange(expectedCombatTarget, expectedChaseTarget, expectedShownTarget, newCombatTarget, true);
	}

	private synchronized boolean commitCombatTargetChange(Creature expectedCombatTarget, VisibleObject expectedChaseTarget,
		VisibleObject expectedShownTarget, Creature newCombatTarget, boolean requireFight) {
		Npc owner = getOwner();
		if (requireFight && !isInState(AIState.FIGHT))
			return false;
		if (requireFight && (newCombatTarget == null || !newCombatTarget.isSpawned() || newCombatTarget.isDead()
			|| getOwner().getAggroList().getTarget(AggroTarget.MOST_HATED) != newCombatTarget))
			return false;
		if (owner.getCombatTarget() != expectedCombatTarget || owner.getChaseTarget() != expectedChaseTarget || owner.getTarget() != expectedShownTarget)
			return false;
		if (isInState(AIState.FIGHT) && (combatTeardown || !combatLifecycleActive || !owner.isSpawned() || isDead()))
			return false;

		Creature oldSlotTarget = attackSlotTarget;
		boolean combatTargetChanged = expectedCombatTarget != newCombatTarget;
		boolean assignNewSlot = isInState(AIState.FIGHT) && newCombatTarget != null && newCombatTarget != owner && oldSlotTarget != newCombatTarget;
		int newDirection = -1;
		if (assignNewSlot)
			newDirection = assignAttackSlotLocked(newCombatTarget);
		if (!owner.compareAndSetCombatTarget(expectedCombatTarget, newCombatTarget)) {
			if (assignNewSlot)
				newCombatTarget.getAttackSlots().release(owner.getObjectId());
			return false;
		}

		if (isInState(AIState.FIGHT) && newCombatTarget != null && newCombatTarget != owner) {
			if (assignNewSlot)
				owner.setAttackDirIndex(newDirection);
			attackSlotTarget = newCombatTarget;
			if (oldSlotTarget != null && oldSlotTarget != newCombatTarget)
				oldSlotTarget.getAttackSlots().release(owner.getObjectId());
			else if (oldSlotTarget == null && expectedCombatTarget != null && expectedCombatTarget != newCombatTarget)
				expectedCombatTarget.getAttackSlots().release(owner.getObjectId());
		} else {
			releaseAttackSlot();
		}
		if (isInState(AIState.FIGHT) && combatTargetChanged) {
			if (newCombatTarget == null && isHiddenCreature(expectedCombatTarget)) {
				deferHiddenTargetGiveup(expectedCombatTarget); // the lost target is hidden: the give-up waits for the end of the running step
			} else {
				getWorkQueue().cancelActionTimers();
				requestCombatAction(); // only schedules the keyed COMBAT_DECISION timer; the decision itself runs later in the work queue
			}
		}
		return true;
	}

	/** Whether the creature is a living spawned creature that this NPC cannot see any more, e.g. a player who went into hide. */
	private boolean isHiddenCreature(Creature creature) {
		return creature != null && creature.isSpawned() && !creature.isDead() && !getOwner().canSee(creature);
	}

	/**
	 * Records the chase target that went out of sight during the fight. While a step runs its end gives the target up (see
	 * {@link AttackManager#giveUpHiddenTarget}). Without a running step the decision follows now. With a running step the decision is only a fallback for a step
	 * that is cut short: it runs shortly after the planned end of the step, when the end did not come.
	 */
	public void deferHiddenTargetGiveup(Creature hidden) {
		synchronized (this) {
			hiddenTarget = hidden;
		}
		long now = System.currentTimeMillis();
		long stepEnd = getWorkQueue().dueTime(NpcTimer.STEP_END); // 0 when no step runs
		requestCombatActionNotBefore(stepEnd == 0 ? now : Math.max(stepEnd, now) + HIDDEN_TARGET_STEP_END_MARGIN_MS);
	}

	/** @return the chase target that went out of sight and waits for its give-up, or null */
	public synchronized Creature pendingHiddenTarget() {
		return hiddenTarget;
	}

	/** Drops the pending give-up of a hidden target, e.g. after it was given up or the fight ended. */
	public synchronized void clearPendingHiddenTarget() {
		hiddenTarget = null;
	}

	/** Updates a shown-target-driven combat target through the same reservation commit as an explicit target switch. */
	public synchronized boolean commitShownCombatTargetChange(Creature expectedCombatTarget, VisibleObject expectedChaseTarget,
		VisibleObject expectedShownTarget, Creature newCombatTarget) {
		return commitCombatTargetChange(expectedCombatTarget, expectedChaseTarget, expectedShownTarget, newCombatTarget, false);
	}

	/**
	 * Switches the combat target to an enemy that is not the most hated creature, through the same reservation commit as an explicit target switch. The
	 * most-hated check is left out: the caller has chosen the enemy by its own rule (see {@link AttackManager#targetTooFar}).
	 */
	public synchronized boolean commitOtherEnemyCombatTarget(Creature expectedCombatTarget, VisibleObject expectedChaseTarget,
		VisibleObject expectedShownTarget, Creature enemy) {
		return commitCombatTargetChange(expectedCombatTarget, expectedChaseTarget, expectedShownTarget, enemy, false);
	}

	/** Releases only a stale reservation for the target being cleared from the shown-target field. */
	public synchronized void releaseAttackSlotIf(Creature expectedTarget) {
		if (attackSlotTarget == expectedTarget)
			releaseAttackSlot();
	}

	/** Drops a given-up creature as combat target and releases its attack slot. A combat target chosen meanwhile stays; the shown target is not touched. */
	public synchronized void dropCombatTarget(Creature target) {
		getOwner().compareAndSetCombatTarget(target, null);
		releaseAttackSlotIf(target);
	}

	private void transferAttackSlotLocked(Creature target) {
		if (target == getOwner())
			target = null;
		Creature oldTarget = attackSlotTarget;
		if (oldTarget == target)
			return;
		if (target != null)
			getOwner().setAttackDirIndex(assignAttackSlotLocked(target));
		attackSlotTarget = target;
		if (oldTarget != null)
			oldTarget.getAttackSlots().release(getOwner().getObjectId());
	}

	private int assignAttackSlotLocked(Creature target) {
		Npc owner = getOwner();
		return target.getAttackSlots().assign(new float[]{target.getX(), target.getY(), target.getZ()},
			new float[]{owner.getX(), owner.getY(), owner.getZ()}, owner.getObjectId());
	}

	/** Remembers a movement-restricting effect that hit the NPC while it walks home. */
	public void rememberReturnRestrictingEffect(Effect effect) {
		returnRestrictingEffects.add(effect);
	}

	/** @return true if the effect was remembered as one that hit the NPC while it walked home */
	public boolean forgetReturnRestrictingEffect(Effect effect) {
		return returnRestrictingEffects.remove(effect);
	}

	public void clearReturnRestrictingEffects() {
		returnRestrictingEffects.clear();
	}

	@Override
	public void onEffectApplied(Effect effect) {
		getWorkQueue().run(() -> {
			ReturningEventHandler.onEffectApplied(this, effect);
		});
	}

	@Override
	public void onEffectEnd(Effect effect) {
		getWorkQueue().run(() -> {
			ReturningEventHandler.onEffectEnd(this, effect);
			if (combatLifecycleActive && isInState(AIState.FIGHT)
				&& (effect.getAbnormals() & AbnormalState.CANT_ATTACK_STATE.getId()) != 0
				&& !getOwner().getEffectController().isInAnyAbnormalState(AbnormalState.CANT_ATTACK_STATE))
				requestCombatAction();
		});
	}

	/** Text of the active state for admin output, e.g. "NpcUseSkillState(skill 17890) on NpcAttackState". */
	public String describeActiveState() {
		NpcState state = activeState();
		StringBuilder text = new StringBuilder();
		while (state != null && state.isTemporary()) {
			text.append(state.getClass().getSimpleName());
			if (state instanceof NpcUseSkillState skillState)
				text.append("(skill ").append(skillState.skillId()).append(")");
			text.append(" on ");
			state = state.below();
		}
		return text.append(state == null ? "none" : state.getClass().getSimpleName()).toString();
	}

	/**
	 * Ends the flight from the target if one runs. The fight below continues with its hate list and its target; the caller decides what follows.
	 */
	public synchronized void endFlightFromTarget() {
		if (activeState instanceof NpcFleeState)
			popState();
	}

	/**
	 * Keeps the remaining flight time of a flight that is left because the NPC strikes its held target. The next flight from the same target continues
	 * with this time; any other fight step forgets it, see {@link #forgetFleeTime}. Called in the work queue only.
	 */
	public synchronized void keepFleeTime(Creature target, long remainingMs) {
		fleeTimeTarget = target;
		fleeTimeRemainingMs = remainingMs;
	}

	/** The kept remaining flight time for this target, or -1; the kept time is consumed. */
	public synchronized long takeFleeTime(Creature target) {
		long remaining = fleeTimeTarget == target ? fleeTimeRemainingMs : -1;
		forgetFleeTime();
		return remaining;
	}

	/** Forgets a kept flight time: the fight went on without a flight, or ended. */
	public synchronized void forgetFleeTime() {
		fleeTimeTarget = null;
		fleeTimeRemainingMs = -1;
	}

	/** Combat decision state for admin output, see {@link NpcAttackDecision}. */
	public String describeCombatSchedule() {
		return attackDecision.describe();
	}

	/**
	 * Replaces the top state of the stack with the state for the given AI state, after popping temporary states above it. Logs the change like
	 * {@link AbstractAI#setStateIfNot}. The AI state itself is not stored here; {@link #getState()} derives it from the active state.
	 */
	@Override
	public synchronized boolean setStateIfNot(AIState newState) {
		AIState oldState = getState();
		if (oldState == newState)
			return false;

		if (isLogging()) {
			AILogger.info(this, "Setting AI state to " + newState);
			if (oldState == AIState.DIED && newState == AIState.FIGHT) {
				StackTraceElement[] stack = new Throwable().getStackTrace();
				for (StackTraceElement elem : stack)
					AILogger.info(this, elem.toString());
			}
		}
		while (states.top().isTemporary() && states.size() > 1)
			states.pop(this);
		states.replaceTop(NpcState.forAiState(newState), this);
		activeState = states.top();
		if (oldState == AIState.FIGHT || oldState == AIState.FLEE)
			getWorkQueue().cancel(NpcTimer.TARGET_CHANGE);
		if (oldState == AIState.RETURNING && newState != AIState.RETURNING)
			setReturningHome(false);
		return true;
	}

	/** Puts a temporary state on top of the stack; the AI state becomes the one of the pushed state. */
	public synchronized void pushState(NpcState state) {
		states.push(state, this);
		activeState = states.top();
	}

	/** Removes the top state; the AI state becomes the one of the state below. */
	public synchronized void popState() {
		states.pop(this);
		activeState = states.top();
	}

	/** Whether the NPC uses a skill now: the skill use state is the active state. */
	public boolean isUsingSkill() {
		return activeState() instanceof NpcUseSkillState;
	}

	/** The exact temporary skill state currently on top, for completion callbacks tied to one cast. */
	public NpcUseSkillState currentSkillUseState() {
		NpcState state = activeState();
		return state instanceof NpcUseSkillState skillState ? skillState : null;
	}

	/**
	 * Puts the skill use state on top of the active state (the skill use state is pushed on top).
	 *
	 * @return false if the NPC already uses a skill
	 */
	public synchronized boolean beginSkillUse(int skillId) {
		if (isUsingSkill())
			return false;
		pushState(new NpcUseSkillState(skillId, activeState()));
		armSkillDeadline(currentSkillUseState());
		return true;
	}

	/**
	 * Plans the emergency reset of a skill use at its result deadline, under the key {@link NpcTimer#SKILL_DEADLINE}; a newer plan replaces the older one.
	 * The deadline can be extended after the plan (the cast starts its result deadline once the state exists), so a timer that fires too early plans itself
	 * again for the current deadline. A timer for a state that is no longer the current skill use does nothing except the check of the reset.
	 */
	private void armSkillDeadline(NpcUseSkillState state) {
		getWorkQueue().schedule(NpcTimer.SKILL_DEADLINE, state.deadline() + 1, () -> {
			if (currentSkillUseState() == state && !state.isOverdue(System.currentTimeMillis()))
				armSkillDeadline(state);
			else
				releaseOverdueSkillUse();
		});
	}

	/** Creates or claims the current skill state for this exact cast instance before it is published as casting. */
	public synchronized NpcUseSkillState registerSkillUse(Skill skill, int skillId) {
		if (combatTeardown || getOwner().getEffectController().isInAnyAbnormalState(AbnormalState.CANT_ATTACK_STATE))
			return null;
		if (!isUsingSkill()) {
			beginSkillUse(skillId);
		} else {
			NpcUseSkillState current = currentSkillUseState();
			Skill currentCast = current.castingSkill();
			if (currentCast != null && currentCast != skill) {
				// A prior cast cleared Creature.casting and reentered an end-cast script. Give the nested
				// cast a distinct state token so the prior finally block cannot finish it, even if both
				// casts use the same skill ID or the nested cast finishes synchronously.
				if (getOwner().isCasting())
					return null;
				NpcUseSkillState replacement = new NpcUseSkillState(skillId, current.below());
				states.replaceTop(replacement, this);
				activeState = replacement;
				armSkillDeadline(replacement);
				return replacement.claim(skill) ? replacement : null;
			}
		}
		NpcUseSkillState state = currentSkillUseState();
		return state != null && state.claim(skill) ? state : null;
	}

	/** Removes the skill use state when the skill is done or aborted; the state below continues, and a paused walk goes on. */
	public void endSkillUse() {
		NpcUseSkillState state;
		synchronized (this) {
			state = currentSkillUseState();
			if (state == null || !state.isAvailableToFinish(null) || !states.popIf(state, this))
				return;
			activeState = states.top();
			getWorkQueue().cancel(NpcTimer.SKILL_DEADLINE);
		}
		getOwner().getMoveController().resumeAfterSkill();
	}

	/** Finishes only the skill state captured by the cast that is ending. */
	public boolean endSkillUse(NpcUseSkillState expectedState) {
		return finishSkillUse(expectedState, null);
	}

	/** Finishes a cast's state only after that exact cast has released or still owns it. */
	public boolean finishSkillUse(NpcUseSkillState expectedState, Skill skill) {
		synchronized (this) {
			if (expectedState == null || states.top() != expectedState || !expectedState.isAvailableToFinish(skill))
				return false;
			if (!states.popIf(expectedState, this))
				return false;
			activeState = states.top();
			getWorkQueue().cancel(NpcTimer.SKILL_DEADLINE);
		}
		getOwner().getMoveController().resumeAfterSkill();
		return true;
	}

	/**
	 * Emergency reset, which runs on every timer and action: a skill use whose result deadline has passed is released,
	 * so the NPC can never stay in the skill state when the cast was cancelled or its finish callback was lost. It runs inside the work queue of the NPC
	 * (from {@link #serialize}, from the {@link NpcTimer#SKILL_DEADLINE} timer and from the combat decision), so it is not queued again. It aborts the
	 * running cast directly with the controller's abortCast(Skill), which finishes the skill state in the same step; if that did not finish
	 * the state, the state is finished here. ATTACK_COMPLETE goes through {@link #onGeneralEvent}, which runs inline inside the work queue.
	 */
	void releaseOverdueSkillUse() {
		NpcUseSkillState state = currentSkillUseState();
		if (state == null || !state.isOverdue(System.currentTimeMillis()))
			return;
		log.warn("NPC {} released overdue skill use of skill {}", getOwner().getName(), state.skillId());
		Skill skill = state.castingSkill();
		if (skill != null)
			getOwner().getController().abortCast(skill);
		// abortCast has usually finished the state already; the state is released either way, so ATTACK_COMPLETE follows in both cases
		if (currentSkillUseState() != state || finishSkillUse(state, skill))
			onGeneralEvent(AIEventType.ATTACK_COMPLETE);
	}

	public void requestCombatAction() {
		if (combatLifecycleActive && !getOwner().getEffectController().isInAnyAbnormalState(AbnormalState.CANT_ATTACK_STATE))
			attackDecision.request();
	}

	/** Requests a combat decision at the given time at the earliest, for example 100 ms after a refused skill. */
	public void requestCombatActionNotBefore(long time) {
		if (combatLifecycleActive && !getOwner().getEffectController().isInAnyAbnormalState(AbnormalState.CANT_ATTACK_STATE))
			attackDecision.requestNotBefore(time);
	}

	/** Called before controller teardown starts canceling casts and removing effects. */
	public synchronized void beginCombatTeardown() {
		++lifecycleGeneration;
		combatTeardown = true;
		combatLifecycleActive = false;
		hiddenTarget = null;
		getWorkQueue().cancelAll();
		setReturningHome(false);
		releaseAttackSlot();
		cancelCombatActions();
		forgetFleeTime();
		getMoveController().cancelDeferredStop(); // a stop of an aborted walk is not sent to a dead or despawned NPC
		getMoveController().forgetUnreachableTarget();
	}

	public long getLifecycleGeneration() {
		return lifecycleGeneration;
	}

	public boolean isActiveLifecycle(long expectedGeneration) {
		return lifecycleGeneration == expectedGeneration && combatLifecycleActive && !combatTeardown && getOwner().isSpawned() && !isDead();
	}

	/** Whether combat callbacks are accepted now: the lifecycle is active and no teardown is running. */
	boolean isCombatActive() {
		return combatLifecycleActive && !combatTeardown;
	}

	public void cancelCombatActions() {
		attackDecision.cancel();
		getWorkQueue().cancelActionTimers();
	}

	public void deferCombatTargetChange(long deadline, Runnable action) {
		attackDecision.deferTargetChange(deadline, action);
	}

	public void cancelDeferredCombatTargetChange() {
		attackDecision.cancelTargetChange();
	}

	/**
	 * Chooses the next action after the chase manager has validated the current target. A chasing NPC whose attack is not ready yet decides
	 * again when it is, also in the middle of a step (it sets a timer for the end of the attack delay).
	 * If the target is in range then, the NPC attacks without a stop packet; its step runs on and the stop follows at the step end.
	 */
	public void continueCombatChase() {
		if (!isInState(AIState.FIGHT))
			return;
		if (isDestinationReached()) {
			requestCombatAction();
			return;
		}
		getOwner().getMoveController().moveToTargetObject();
		if (getOwner().getGameStats().getAttackCooldownRemaining() > 0)
			requestCombatAction();
	}

	/**
	 * Crowd control runs in the NPC's work queue: immediately when the work queue is free, otherwise right after the action that is running.
	 */
	public void interruptForCrowdControl(Creature effector) {
		getWorkQueue().run(() -> {
			if (combatTeardown)
				return;
			EffectController effects = getOwner().getEffectController();
			synchronized (this) {
				if (combatTeardown)
					return;
				AIState activeRestriction = effects.isUnderFear() ? AIState.FEAR : effects.isConfused() ? AIState.CONFUSE : null;
				if (activeRestriction == null)
					return; // fear and confusion both ended before this action ran: nothing to interrupt
				if (!setStateIfNot(activeRestriction))
					return;
			}
			cancelCombatActions();
			getOwner().getController().cancelCurrentSkill(effector);
			getOwner().getMoveController().abortMove();
		});
	}

	/**
	 * Re-evaluates fear/confuse ownership after an effect itself has been released. Runs in the work queue as one ordered action; the caller decides about
	 * the position packet itself.
	 */
	public void onFearOrConfuseEffectEnded() {
		getWorkQueue().run(() -> {
			EffectController effects = getOwner().getEffectController();
			synchronized (this) {
				if (combatTeardown)
					return;
				if (effects.isUnderFear()) {
					setStateIfNot(AIState.FEAR);
					return;
				}
				if (effects.isConfused()) {
					setStateIfNot(AIState.CONFUSE);
					return;
				}
				if (getState() != AIState.FEAR && getState() != AIState.CONFUSE || !setStateIfNot(AIState.IDLE))
					return;
			}
			getOwner().getMoveController().abortMove();
			boolean restricted;
			synchronized (this) {
				restricted = effects.isUnderFear() || effects.isConfused() || combatTeardown || getState() != AIState.IDLE;
			}
			if (!restricted)
				onCreatureEvent(AIEventType.ATTACK, getOwner());
		});
	}

	protected NpcTemplate getObjectTemplate() {
		return getOwner().getObjectTemplate();
	}

	protected SpawnTemplate getSpawnTemplate() {
		return getOwner().getSpawn();
	}

	protected NpcLifeStats getLifeStats() {
		return getOwner().getLifeStats();
	}

	protected Race getRace() {
		return getOwner().getRace();
	}

	protected TribeClass getTribe() {
		return getOwner().getTribe();
	}

	protected EffectController getEffectController() {
		return getOwner().getEffectController();
	}

	protected KnownList getKnownList() {
		return getOwner().getKnownList();
	}

	protected AggroList getAggroList() {
		return getOwner().getAggroList();
	}

	protected NpcSkillList getSkillList() {
		return getOwner().getSkillList();
	}

	protected VisibleObject getCreator() {
		return getOwner().getCreator();
	}

	/**
	 * DEPRECATED as movements will be processed as commands only from ai
	 */
	protected NpcMoveController getMoveController() {
		return getOwner().getMoveController();
	}

	protected int getNpcId() {
		return getOwner().getNpcId();
	}

	protected int getCreatorId() {
		return getOwner().getCreatorId();
	}

	protected boolean isInRange(VisibleObject object, int range) {
		return PositionUtil.isInRange(getOwner(), object, range);
	}

	@Override
	protected void handleActivate() {
		ActivateEventHandler.onActivate(this);
	}

	@Override
	protected void handleDeactivate() {
		if (SiegeConfig.BALAUR_AUTO_ASSAULT && getOwner() instanceof SiegeNpc || getOwner().isRaidMonster())
			return;
		ActivateEventHandler.onDeactivate(this);
	}

	@Override
	protected void handleBeforeSpawned() {
		getWorkQueue().cancelAll(); // timers of a previous life of this same object must not survive into this one; before the pre-spawn scripts, which may plan new ones
		SpawnEventHandler.onBeforeSpawn(this);
	}

	@Override
	protected void handleSpawned() {
		combatTeardown = false;
		combatLifecycleActive = true;
		setReturningHome(false); // a NPC that died or despawned on its way home starts fresh
		forgetFleeTime();
		getMoveController().forgetUnreachableTarget();
		clearReturnRestrictingEffects();
		SpawnEventHandler.onSpawn(this);
		ShoutEventHandler.onSpawn(this);
	}

	@Override
	protected void handleDespawned() {
		beginCombatTeardown();
		clearReturnRestrictingEffects();
		ShoutEventHandler.onBeforeDespawn(this);
		SpawnEventHandler.onDespawn(this);
	}

	@Override
	protected void handleDied() {
		beginCombatTeardown();
		clearReturnRestrictingEffects();
		DiedEventHandler.onDie(this);
	}

	@Override
	protected void handleMoveArrived() {
		ShoutEventHandler.onReachedWalkPoint(this);
	}

	@Override
	protected void handleTargetChanged(Creature creature) {
		ShoutEventHandler.onSwitchedTarget(this, creature);
	}

	@Override
	public boolean ask(AIQuestion question) {
		return switch (question) {
			case CAN_SHOUT -> AIConfig.SHOUTS_ENABLE && NpcShoutsService.getInstance().mayShout(getOwner());
			case ALLOW_RESPAWN -> SiegeService.getInstance().isRespawnAllowed(getOwner());
			case ALLOW_DECAY, REWARD_AP_XP_DP_LOOT, REWARD_LOOT -> true;
			case IS_IMMUNE_TO_ABNORMAL_STATES -> getOwner().isBoss() || getOwner().hasStatic();
			case REWARD_AP -> {
				WorldType wt = getOwner().getWorldType();
				yield wt == WorldType.ABYSS || wt != WorldType.ELYSEA && wt != WorldType.ASMODAE && apRewardingRaces.contains(getRace());
			}
			case REMOVE_EFFECTS_ON_MAP_REGION_DEACTIVATE -> !getOwner().isInInstance();
			default -> false;
		};
	}

	@Override
	public boolean isDestinationReached() {
		return activeState().isDestinationReached(this);
	}

	@Override
	protected void handleMoveValidate() {
		MoveEventHandler.onMoveValidate(this);
	}

	@Override
	protected void handleCreatureMoved(Creature creature) {
		CreatureEventHandler.onCreatureMoved(this, creature);
	}

	public boolean isMoveSupported() {
		return getOwner().getGameStats().getMovementSpeed().getCurrent() > 0 && !isInSubState(AISubState.FREEZE);
	}

	/**
	 * NCsoft uses different non-visible npcs as a sensor to trigger different events
	 */
	public void handleCreatureDetected(Creature creature) {

	}
}
