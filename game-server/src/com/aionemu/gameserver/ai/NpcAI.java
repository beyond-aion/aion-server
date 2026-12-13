package com.aionemu.gameserver.ai;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.ai.handler.*;
import com.aionemu.gameserver.ai.manager.AttackManager;
import com.aionemu.gameserver.ai.manager.DeferredGiveUp;
import com.aionemu.gameserver.ai.manager.FightTick;
import com.aionemu.gameserver.ai.manager.GiveUpReason;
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
	/**
	 * Milliseconds after the end of the running step at which a decision runs a pending give-up again, in case the step was cut short and its end never comes.
	 */
	static final long GIVE_UP_STEP_END_MARGIN_MS = 50;

	private static final EnumSet<Race> apRewardingRaces = EnumSet.of(Race.ASMODIANS, Race.DARK, Race.DRAGON, Race.DRAGONET, Race.DRAKAN, Race.ELYOS,
			Race.GCHIEF_DARK, Race.GCHIEF_DRAGON, Race.GCHIEF_LIGHT, Race.GHENCHMAN_DARK, Race.GHENCHMAN_LIGHT, Race.LIGHT, Race.LIZARDMAN, Race.NAGA,
			Race.SIEGEDRAKAN);
	private final NpcAttackDecision attackDecision;
	/**
	 * The reactions of this NPC raised while an effect is applied to it; they run after the whole application, see {@link #applyThenReact}.
	 */
	private final NpcReactionHold reactionHold = new NpcReactionHold();
	/**
	 * The return trip that was running when the outermost application of an effect on this thread began; set only during that application, see {@link #applyThenReact}.
	 */
	private final ThreadLocal<NpcReturnTrip> tripAtApplicationStart = new ThreadLocal<>();
	private final NpcStateStack states;
	/**
	 * The top state of the stack, kept for reading without the lock. Written under the AI lock whenever the stack changes.
	 */
	private volatile NpcState activeState;
	/**
	 * The map region of the NPC is inactive (substate FREEZE). Unlike a state detail it survives state changes.
	 */
	private volatile boolean frozen;
	/**
	 * True from the moment the NPC gave up and walks home until it is home again or fights again.
	 */
	private volatile boolean returningHome;
	/**
	 * Current bounded return-home attempt, or null when the NPC is not returning.
	 */
	private volatile NpcReturnTrip returnTrip;
	/**
	 * The trip whose arrival at home the running BACK_HOME dispatch completes, or null. Set and read only inside the work queue: the dispatch sets it in a
	 * work queue action and handles BACK_HOME inline there, so no other event of this NPC can see it.
	 */
	private NpcReturnTrip returnTripCompletionContext;
	/**
	 * Combat callbacks are ignored from teardown until the next completed spawn.
	 */
	private volatile boolean combatLifecycleActive;
	/**
	 * True only during despawn/death teardown; false initially to permit pre-spawn scripts.
	 */
	private volatile boolean combatTeardown;
	/**
	 * Monotonic lifecycle token for delayed work across despawn/death and respawn of this AI.
	 */
	private volatile long lifecycleGeneration;
	/**
	 * The creature whose AttackSlots entry is currently owned by this NPC.
	 */
	private volatile Creature attackSlotTarget;
	/**
	 * Movement-restricting effects (root, stun, ...) that hit the NPC on its way home. When one ends at home, the NPC fights its effector again.
	 */
	private final Set<Effect> returnRestrictingEffects = ConcurrentHashMap.newKeySet();
	/**
	 * Delayed effects applied while their return trip counted, until their abnormal states are set (see {@link #onEffectStateSet}) or they end.
	 */
	private final Map<Effect, NpcReturnTrip> stateDelayedTrips = new ConcurrentHashMap<>();
	/**
	 * The target of a kept flight time, see {@link #keepFleeTime}; null when none is kept.
	 */
	private Creature fleeTimeTarget;
	/**
	 * The remaining flight time kept for {@link #fleeTimeTarget}, in milliseconds; -1 when none is kept.
	 */
	private long fleeTimeRemainingMs = -1;
	/**
	 * The give-up that waits for the end of the running action (a movement step, an attack or skill animation), or null: a chase target that went out of
	 * sight, or a chase time that ran out during an action. See {@link #deferGiveUp} and {@link AttackManager#runDeferredGiveUp}. Guarded by this.
	 */
	private DeferredGiveUp deferredGiveUp;
	/**
	 * The kind of the return that the give-up in progress starts, or null when none was given up. The return trip reads it when it begins and takes the
	 * default {@link ReturnKind#RUN_HOME} without one. Cleared when the trip ends and after an event of a give-up that started no return (see
	 * {@link #settleReturnKind}).
	 */
	private volatile ReturnKind pendingReturnKind;
	/**
	 * True while the return trip runs that a standing or randomly walking NPC started without having fought, see {@link #startWalkHomeWithoutFight}.
	 */
	private volatile boolean returnWithoutFight;

	public NpcAI(Npc owner) {
		super(owner);
		states = new NpcStateStack(NpcState.forAiState(AIState.CREATED));
		activeState = states.top();
		attackDecision = new NpcAttackDecision(this);
	}

	/**
	 * @return the per-NPC pending work and scheduler
	 */
	public NpcWorkQueue getWorkQueue() {
		return getOwner().getWorkQueue();
	}

	/**
	 * Lifecycle events are executed before the caller continues, every other event is queued in arrival order on the NPC's work queue.
	 */
	@Override
	protected void serialize(AIEventType event, Runnable action) {
		if (isLifecycleEvent(event)) {
			reactionHold.flush(); // the reactions collected so far come before the lifecycle event
			getWorkQueue().runNow(() -> {
				releaseOverdueSkillUse();
				action.run();
			});
		} else
			reactInWorkQueue(() -> {
				releaseOverdueSkillUse();
				action.run();
			});
	}

	/**
	 * Runs the application of an effect on this NPC. The reactions raised by the same thread meanwhile run after the whole application, so the NPC does
	 * not react to a hit at its old position. The return trip running when the outermost application begins is recorded, so a restricting effect of this
	 * application counts for the return only if that trip was already running, see {@link #countedReturnTrip}.
	 */
	@Override
	public void applyThenReact(Runnable application) {
		if (reactionHold.isHolding()) {
			reactionHold.hold(application); // a nested application: the outer one keeps the trip it began with
			return;
		}
		tripAtApplicationStart.set(returnTrip);
		try {
			reactionHold.hold(application);
		} finally {
			tripAtApplicationStart.remove();
		}
	}

	/**
	 * Runs a reaction in the work queue of this NPC. While an effect is applied on this thread, the reaction waits until the application is done.
	 */
	private void reactInWorkQueue(Runnable reaction) {
		Runnable queued = () -> getWorkQueue().run(reaction);
		if (!reactionHold.defer(queued))
			queued.run();
	}

	private static boolean isLifecycleEvent(AIEventType event) {
		return switch (event) {
			case BEFORE_SPAWNED, SPAWNED, DESPAWNED, DIED -> true;
			default -> false;
		};
	}

	/**
	 * The active state: the top of the state stack.
	 */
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
		if (currentSubState == newSubState)
			return false;
		if (newSubState == AISubState.FREEZE) {
			frozen = true;
		} else {
			frozen = false;
			NpcState state = baseState();
			if (state != null)
				state.setDetail(newSubState);
		}
		logSubStateChange(currentSubState, newSubState);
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

	/**
	 * Whether hate and damage are ignored on the way home: the trip runs home after a give-up of a chase time, a distance or a path, and it takes no hate
	 * that would wake it up.
	 */
	public boolean isIgnoringAggroWhileReturning() {
		return isReturningHome() && !acceptsAggroWhileReturning();
	}

	/**
	 * Whether the walk home accepts hate and damage, so an attack or a taunt starts the fight again at once. This is the kind of the current trip, whether or not
	 * the NPC is blocked by a restriction.
	 */
	public boolean acceptsAggroWhileReturning() {
		NpcReturnTrip trip = returnTrip;
		return trip != null && trip.kind() == ReturnKind.WALK_HOME;
	}

	/**
	 * Whether the NPC acts like an idle one now, so it notices creatures and is noticed as an idle NPC is: idle and walking NPCs, and the walk home that
	 * accepts hate. A blocked walk home stays idle-like here, so the events still reach their handlers; see {@link #reactsLikeIdle}.
	 */
	@Override
	public boolean isIdleLikeState() {
		return super.isIdleLikeState() || (isInState(AIState.RETURNING) && acceptsAggroWhileReturning());
	}

	/**
	 * Whether the NPC reacts to creatures like an idle one right now: {@link #isIdleLikeState} and not blocked by a restriction on its way home. A blocked
	 * NPC waits for its teleport to the return goal and neither fights nor aggroes; its damage stays booked.
	 */
	public boolean reactsLikeIdle() {
		return isIdleLikeState() && !isReturnBlocked();
	}

	/**
	 * Whether a movement-restricting effect hit the NPC during its current return trip, so it waits for its teleport to the return goal.
	 */
	public boolean isReturnBlocked() {
		NpcReturnTrip trip = returnTrip;
		return isInState(AIState.RETURNING) && trip != null && trip.isBlocked();
	}

	/**
	 * Whether a movement-restricting effect (see {@link AbnormalState#CANT_MOVE_STATE}) keeps the NPC from its way home. On a run home every restricting effect does.
	 * On a walk home only an effector the NPC cannot see does: the NPC sees a visible effector and fights it instead, see {@link AttackEventHandler}. A
	 * missing effector counts as not seen.
	 */
	public boolean restrictsReturn(Effect effect) {
		return restrictsReturn(effect, returnTrip);
	}

	/**
	 * Whether the effect restricts the given return trip. A trip that is not the running one is restricted by nothing.
	 */
	public boolean restrictsReturn(Effect effect, NpcReturnTrip trip) {
		if (trip == null || trip != returnTrip || !isReturningHome() || (effect.getAbnormals() & AbnormalState.CANT_MOVE_STATE.getId()) == 0)
			return false;
		if (trip.kind() != ReturnKind.WALK_HOME)
			return true;
		Creature effector = effect.getEffector();
		return effector == null || !getOwner().canSee(effector);
	}

	/**
	 * Gives up the fight because the target cannot be attacked any more: it is dead, gone, hidden or otherwise invalid. The walk home that follows accepts hate
	 * and damage again, so a taunt or an attack makes the NPC fight again at once.
	 */
	public void giveUpInvalidTarget() {
		giveUp(ReturnKind.WALK_HOME);
	}

	/**
	 * Gives up the fight because of the chase time, the distance or home rules, or a path that failed. The walk home that follows ignores hate and damage.
	 */
	public void giveUpTarget() {
		giveUp(ReturnKind.RUN_HOME);
	}

	private void giveUp(ReturnKind kind) {
		getWorkQueue().run(() -> {
			releaseOverdueSkillUse();
			if (!canAcceptEvent(AIEventType.TARGET_GIVEUP))
				return;
			pendingReturnKind = kind;
			// The event may be deferred by a reaction hold; its handler settles the pending kind when it ends (see TargetEventHandler.onTargetGiveup).
			onGeneralEvent(AIEventType.TARGET_GIVEUP);
		});
	}

	/**
	 * Marks the fight as given up with a target that cannot be attacked any more, before the decision that starts the walk home; see {@link #giveUpInvalidTarget}.
	 */
	public void markInvalidTargetGiveUp() {
		pendingReturnKind = ReturnKind.WALK_HOME;
	}

	/**
	 * Drops the pending kind of a give-up once no return runs. A give-up that started a walk home keeps it until the trip ends.
	 */
	public void settleReturnKind() {
		if (!isReturningHome()) {
			pendingReturnKind = null;
			returnWithoutFight = false;
		}
	}

	/**
	 * A NPC that stands or walks randomly, was moved away from its spawn point, and is attacked by a creature it cannot see, walks home without having
	 * fought: no attack state and no weapon emote. It starts the walk home the way a NOT_AT_HOME does, with the walk-home kind. The handler runs at once and
	 * the kind is settled after it, so a kind that starts no return does not remain. A random walk is stopped first: its pending next point is cancelled and
	 * the walk stops where the NPC stands, and the walk home starts after its delay. A movement restriction that is active then holds the walk home until it
	 * ends. After the walk home the NPC idles, and the random walk resumes from there. Does nothing for a path walker, a NPC at its spawn point, a NPC in
	 * another state than idle or walking, or a NPC that cannot move.
	 */
	public void startWalkHomeWithoutFight() {
		Npc owner = getOwner();
		boolean standing = isInState(AIState.IDLE) || isInState(AIState.WALKING);
		if (!standing || !owner.isSpawned() || isDead() || owner.isPathWalker() || owner.isAtSpawnLocation() || !isMoveSupported())
			return;
		if (isInState(AIState.WALKING)) {
			getWorkQueue().cancelActionTimers(); // the pending next random point of the walk
			owner.getMoveController().abortMove(); // the random walk ends here; the walk home starts after its start delay
		}
		pendingReturnKind = ReturnKind.WALK_HOME;
		returnWithoutFight = true;
		try {
			ReturningEventHandler.onNotAtHome(this);
		} finally {
			settleReturnKind();
		}
	}

	/**
	 * Whether the running return trip was started by {@link #startWalkHomeWithoutFight}; such a trip sends no put-away emote.
	 */
	public boolean isReturnWithoutFight() {
		return returnWithoutFight && isReturningHome();
	}

	/**
	 * Ends the current return trip and cancels its deadline and its delayed restriction teleport. A trip that begins later plans its own.
	 */
	private void clearReturnTrip() {
		pendingReturnKind = null;
		returnWithoutFight = false;
		getWorkQueue().cancel(NpcTimer.RETURN_RESTRICTION_TELEPORT);
		if (returnTrip == null)
			return;
		returnTrip = null;
		getWorkQueue().cancel(NpcTimer.RETURN_DEADLINE);
	}

	/**
	 * Starts a return attempt or returns the same attempt when movement is being restarted. The kind is the pending kind of the give-up, or a run home without
	 * one. Only a run home gets the deadline; a walk home has none.
	 */
	public synchronized NpcReturnTrip beginReturnTrip(long runTimeoutMs) {
		if (!isInState(AIState.RETURNING) || combatTeardown || !combatLifecycleActive || !getOwner().isSpawned() || isDead())
			return null;
		if (returningHome && returnTrip != null)
			return returnTrip;
		ReturnKind kind = pendingReturnKind == null ? ReturnKind.RUN_HOME : pendingReturnKind;
		returningHome = true;
		returnTrip = new NpcReturnTrip(kind, kind == ReturnKind.RUN_HOME ? System.currentTimeMillis() + runTimeoutMs : 0);
		return returnTrip;
	}

	public NpcReturnTrip currentReturnTrip() {
		return returnTrip;
	}

	/**
	 * Reads the current trip without claiming it; callback gates use its identity to reject stale timers.
	 */
	public boolean isCurrentReturnTrip(NpcReturnTrip trip) {
		return trip != null && returnTrip == trip && returningHome && isInState(AIState.RETURNING)
				&& !combatTeardown && combatLifecycleActive && getOwner().isSpawned() && !isDead();
	}

	/**
	 * Claims one return-goal fallback, optionally requiring the trip's lifetime deadline to have elapsed.
	 */
	public boolean claimReturnFallback(NpcReturnTrip trip, boolean requireElapsedDeadline) {
		return isCurrentReturnTrip(trip) && (!requireElapsedDeadline || trip.isDeadlinePassed(System.currentTimeMillis()))
				&& trip.claimTimeout() && isCurrentReturnTrip(trip);
	}

	/**
	 * Claims a route-point return and changes to WALK_PATH atomically; later combat transitions invalidate its delayed movement work.
	 */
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

	/**
	 * Claims exact spawn arrival, commits IDLE, then dispatches the ordinary BACK_HOME event with this trip's context; runs in the work queue so the trip context is set on the thread that handles the event.
	 */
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

	/**
	 * Returns and consumes the trip context for the synchronous BACK_HOME handler dispatch.
	 */
	public boolean hasReturnTripCompletionContext() {
		return returnTripCompletionContext != null;
	}

	public NpcReturnTrip consumeReturnTripCompletionContext() {
		NpcReturnTrip trip = returnTripCompletionContext;
		return trip != null && trip.consumeCompletionContext() ? trip : null;
	}

	/**
	 * Reserves the attack slot on the current combat target when entering FIGHT.
	 */
	public synchronized boolean reserveAttackSlotFor(Creature target) {
		if (!isInState(AIState.FIGHT) || combatTeardown || !getOwner().isSpawned() || isDead())
			return false;
		transferAttackSlotLocked(target);
		return true;
	}

	/**
	 * Releases the actual reservation owner, even if the shown or combat target has since changed.
	 */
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
				deferGiveUp(expectedCombatTarget, GiveUpReason.LOST_TARGET); // the lost target is hidden: the give-up waits for the end of the running step
			} else {
				getWorkQueue().cancelActionTimers();
				requestCombatAction(); // only schedules the keyed COMBAT_DECISION timer; the decision itself runs later in the work queue
			}
		}
		return true;
	}

	/**
	 * Whether the creature is a living spawned creature that this NPC cannot see any more, e.g. a player who went into hide.
	 */
	private boolean isHiddenCreature(Creature creature) {
		return creature != null && creature.isSpawned() && !creature.isDead() && !getOwner().canSee(creature);
	}

	/**
	 * Records a give-up that waits for the end of the running action, and plans the next combat decision (see {@link #wakeAfterRunningAction}). A chase target
	 * that went out of sight is given up at the end of the running step (see {@link AttackManager#runDeferredGiveUp}); a chase time that ran out during an
	 * action waits for the end of the step and of the animation in the same way.
	 */
	public void deferGiveUp(Creature target, GiveUpReason reason) {
		synchronized (this) {
			deferredGiveUp = new DeferredGiveUp(target, reason);
		}
		wakeAfterRunningAction();
	}

	/**
	 * Plans the next combat decision for the end of the running step, plus a margin in case the step is cut short; without a running step, now. The decision
	 * itself waits for an attack or skill animation that still runs.
	 */
	public void wakeAfterRunningAction() {
		long now = System.currentTimeMillis();
		long stepEnd = getWorkQueue().dueTime(NpcTimer.STEP_END); // 0 when no step runs
		requestCombatActionNotBefore(stepEnd == 0 ? now : Math.max(stepEnd, now) + GIVE_UP_STEP_END_MARGIN_MS);
	}

	/**
	 * @return the give-up that waits for the end of the running action, or null
	 */
	public synchronized DeferredGiveUp pendingGiveUp() {
		return deferredGiveUp;
	}

	/**
	 * Drops the pending give-up, e.g. after it ran, a renewal cancelled it, or the fight ended.
	 */
	public synchronized void clearPendingGiveUp() {
		deferredGiveUp = null;
	}

	/**
	 * Updates a shown-target-driven combat target through the same reservation commit as an explicit target switch.
	 */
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

	/**
	 * Releases only a stale reservation for the target being cleared from the shown-target field.
	 */
	public synchronized void releaseAttackSlotIf(Creature expectedTarget) {
		if (attackSlotTarget == expectedTarget)
			releaseAttackSlot();
	}

	/**
	 * Drops a given-up creature as combat target and releases its attack slot. A combat target chosen meanwhile stays; the shown target is not touched.
	 */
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

	/**
	 * Remembers a movement-restricting effect that hit the NPC while it walks home.
	 */
	public void rememberReturnRestrictingEffect(Effect effect) {
		returnRestrictingEffects.add(effect);
	}

	/**
	 * @return true if the effect was remembered as one that hit the NPC while it walked home
	 */
	public boolean forgetReturnRestrictingEffect(Effect effect) {
		return returnRestrictingEffects.remove(effect);
	}

	public void clearReturnRestrictingEffects() {
		returnRestrictingEffects.clear();
	}

	@Override
	public void onEffectApplied(Effect effect) {
		NpcReturnTrip trip = countedReturnTrip();
		if (effect.hasStateDelay()) {
			// the abnormal flags of a delayed effect are set later, see onEffectStateSet; the counted trip is kept until then
			if (trip != null)
				stateDelayedTrips.put(effect, trip);
			return;
		}
		// Blocks the trip at once, not in the held reaction: an attack held in the same flush must already see the block. Only the counted trip is blocked.
		if (trip != null && restrictsReturn(effect, trip))
			trip.block();
		reactInWorkQueue(() -> ReturningEventHandler.onEffectApplied(this, effect, trip));
	}

	/**
	 * The abnormal states of a delayed effect are set now. The trip that counted when the effect was applied decides, as for an undelayed effect; the
	 * effect is handled once, because it is removed from the kept trips.
	 */
	@Override
	public void onEffectStateSet(Effect effect) {
		NpcReturnTrip trip = stateDelayedTrips.remove(effect);
		if (trip == null)
			return;
		if (restrictsReturn(effect, trip))
			trip.block();
		reactInWorkQueue(() -> ReturningEventHandler.onEffectApplied(this, effect, trip));
	}

	/**
	 * The return trip that counts for a restricting effect applied now: the trip that was running when the outermost application of the effect began, if it
	 * still runs. A trip that the same application starts does not count: the walk home that a hit starts (its attack reaction runs after the hit, possibly
	 * deferred) does not make the pull of that hit a restriction of the walk, so the first hit of an attacker that cannot be seen does not teleport the NPC
	 * home. Outside an application the running trip counts. Returns null if no trip counts.
	 */
	private NpcReturnTrip countedReturnTrip() {
		NpcReturnTrip start = reactionHold.isHolding() ? tripAtApplicationStart.get() : returnTrip;
		return start != null && start == returnTrip ? start : null;
	}

	@Override
	public void onEffectEnd(Effect effect) {
		stateDelayedTrips.remove(effect); // an effect that ended before its state was set is never announced
		reactInWorkQueue(() -> ReturningEventHandler.onEffectEnd(this, effect));
	}

	/**
	 * Restarts the combat decision after the last CANT_ATTACK_STATE restriction ended. The effect controller calls it once it has released the flags, so a
	 * script that overrides {@link #onEffectEnd} cannot skip the restart. Runs in the work queue; a decision that is still restricted does nothing.
	 */
	public void onCantAttackStateReleased() {
		reactInWorkQueue(() -> {
			if (combatLifecycleActive && isInState(AIState.FIGHT))
				requestCombatAction();
		});
	}

	/**
	 * Text of the active state for admin output, e.g. "NpcUseSkillState(skill 17890) on NpcAttackState".
	 */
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

	/**
	 * The kept remaining flight time for this target, or -1; the kept time is consumed.
	 */
	public synchronized long takeFleeTime(Creature target) {
		long remaining = fleeTimeTarget == target ? fleeTimeRemainingMs : -1;
		forgetFleeTime();
		return remaining;
	}

	/**
	 * Forgets a kept flight time: the fight went on without a flight, or ended.
	 */
	public synchronized void forgetFleeTime() {
		fleeTimeTarget = null;
		fleeTimeRemainingMs = -1;
	}

	/**
	 * Combat decision state for admin output, see {@link NpcAttackDecision}.
	 */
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

		while (states.top().isTemporary() && states.size() > 1)
			states.pop(this);
		states.replaceTop(NpcState.forAiState(newState), this);
		activeState = states.top();
		if (oldState == AIState.FIGHT || oldState == AIState.FLEE)
			getWorkQueue().cancel(NpcTimer.TARGET_CHANGE);
		if (oldState == AIState.RETURNING && newState != AIState.RETURNING)
			setReturningHome(false);
		if (newState != AIState.FIGHT)
			cancelFightTick();
		logStateChange(oldState, newState);
		return true;
	}

	/**
	 * Puts a temporary state on top of the stack; the AI state becomes the one of the pushed state. A flight (leaving FIGHT) cancels the fight tick.
	 */
	public synchronized void pushState(NpcState state) {
		AIState before = getState();
		states.push(state, this);
		activeState = states.top();
		if (!isInState(AIState.FIGHT))
			cancelFightTick();
		logStackChange(state, before, true);
	}

	/**
	 * Removes the top state; the AI state becomes the one of the state below. A fight that is back on top starts its fight tick again.
	 */
	public synchronized void popState() {
		NpcState popped = activeState;
		AIState before = getState();
		states.pop(this);
		activeState = states.top();
		startFightTick();
		logStackChange(popped, before, false);
	}

	/**
	 * Logs a temporary state put on or taken from the stack: a skill use under SKILL, a flight under FLEE_RETURN, other states under STATE.
	 */
	private void logStackChange(NpcState state, AIState before, boolean pushed) {
		if (!isLogging())
			return;
		if (state instanceof NpcUseSkillState skillState) {
			AILogger.transition(this, AiLogCategory.SKILL, "skill " + skillState.skillId() + (pushed ? " started" : " ended"));
		} else {
			AiLogCategory category = state instanceof NpcFleeState ? AiLogCategory.FLEE_RETURN : AiLogCategory.STATE;
			AILogger.transition(this, category, before + " -> " + getState());
		}
	}

	/**
	 * Whether the NPC uses a skill now: the skill use state is the active state.
	 */
	public boolean isUsingSkill() {
		return activeState() instanceof NpcUseSkillState;
	}

	/**
	 * The exact temporary skill state currently on top, for completion callbacks tied to one cast.
	 */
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

	/**
	 * Creates or claims the current skill state for this exact cast instance before it is published as casting.
	 */
	public synchronized NpcUseSkillState registerSkillUse(Skill skill, int skillId) {
		if (combatTeardown || getOwner().getEffectController().isInAnyAbnormalStateOrPending(AbnormalState.CANT_ATTACK_STATE))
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

	/**
	 * Removes the skill use state when the skill is done or aborted; the state below continues, and a paused walk goes on.
	 */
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

	/**
	 * Finishes only the skill state captured by the cast that is ending.
	 */
	public boolean endSkillUse(NpcUseSkillState expectedState) {
		return finishSkillUse(expectedState, null);
	}

	/**
	 * Finishes a cast's state only after that exact cast has released or still owns it.
	 */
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

	/**
	 * Requests a combat decision at the given time at the earliest, for example 100 ms after a refused skill.
	 */
	public void requestCombatActionNotBefore(long time) {
		if (combatLifecycleActive && !getOwner().getEffectController().isInAnyAbnormalState(AbnormalState.CANT_ATTACK_STATE))
			attackDecision.requestNotBefore(time);
	}

	/**
	 * Called before controller teardown starts canceling casts and removing effects.
	 */
	public synchronized void beginCombatTeardown() {
		++lifecycleGeneration;
		combatTeardown = true;
		combatLifecycleActive = false;
		deferredGiveUp = null;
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

	/**
	 * Whether combat callbacks are accepted now: the lifecycle is active and no teardown is running.
	 */
	boolean isCombatActive() {
		return combatLifecycleActive && !combatTeardown;
	}

	public void cancelCombatActions() {
		attackDecision.cancel();
		getWorkQueue().cancelActionTimers();
	}

	/**
	 * Starts the repeating AI tick of a fighting NPC, one period from now (see {@link NpcTick#periodMs}). The tick runs only in FIGHT, for a living spawned NPC
	 * whose combat lifecycle is active. A pending tick is kept, so one fight has one tick however often this is called.
	 */
	public void startFightTick() {
		if (!fightTickMayRun() || getWorkQueue().isPending(NpcTimer.FIGHT_TICK))
			return;
		getWorkQueue().schedule(NpcTimer.FIGHT_TICK, System.currentTimeMillis() + NpcTick.periodMs(getOwner().getObjectId()), this::fightTickDue);
	}

	/**
	 * The fight tick is due: it runs the checks, then plans the next tick, which does nothing when the NPC has left the fight.
	 */
	private void fightTickDue() {
		FightTick.run(this);
		startFightTick();
	}

	/**
	 * Whether a fight tick may run now: the NPC is in FIGHT, alive and spawned, and its combat lifecycle is active.
	 */
	public boolean fightTickMayRun() {
		Npc npc = getOwner();
		return isInState(AIState.FIGHT) && isCombatActive() && npc.isSpawned() && !npc.isDead();
	}

	private void cancelFightTick() {
		getWorkQueue().cancel(NpcTimer.FIGHT_TICK);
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
