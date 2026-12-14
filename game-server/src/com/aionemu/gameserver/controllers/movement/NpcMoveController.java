package com.aionemu.gameserver.controllers.movement;

import java.util.function.BooleanSupplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.ai.*;
import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.ai.handler.FollowEventHandler;
import com.aionemu.gameserver.ai.handler.TargetEventHandler;
import com.aionemu.gameserver.ai.manager.AttackManager;
import com.aionemu.gameserver.ai.manager.SimpleAttackManager;
import com.aionemu.gameserver.ai.manager.WalkManager;
import com.aionemu.gameserver.configs.main.GeoDataConfig;
import com.aionemu.gameserver.configs.main.GeoDataConfig.Mode;
import com.aionemu.gameserver.geoEngine.navigation.model.Graph;
import com.aionemu.gameserver.geoEngine.navigation.movement.StoredPath;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.model.templates.spawns.SpawnTemplate;
import com.aionemu.gameserver.model.templates.walker.RouteStep;
import com.aionemu.gameserver.model.templates.walker.WalkerTemplate;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.world.World;
import com.aionemu.gameserver.world.geo.GeoService;
import com.aionemu.gameserver.world.zone.ZoneUpdateService;

/**
 * @author ATracer
 */
public class NpcMoveController extends CreatureMoveController<Npc> {

	private static final Logger log = LoggerFactory.getLogger(NpcMoveController.class);

	private final NpcMoveTimers timers;
	private final NpcMovementPackets packets;
	private final NpcStepTracker stepTracker;
	private final NpcMoveGoal goal;
	private final NpcWalkerRoute route;
	private final NpcNavigationRetry retry;
	private final NpcGiveUpTracker giveUpTracker = new NpcGiveUpTracker();

	private boolean pausedForRestriction;

	/**
	 * True while the walk waits for a skill to end, see {@link #pauseForSkill}.
	 */
	private boolean pausedForSkill;
	private NpcNavigator navigation;

	/*
	 * All movement state is read and written in the work queue of the NPC only, so it needs no lock: every public method that changes it hands a call from
	 * another thread to the work queue first. Other threads only read the position (currentX, currentY, currentZ, currentPosition, currentWalkCurve), which
	 * is computed from the volatile step and committed position and the stored world position, and the movement packet fields (target, mask, in move),
	 * as before. The movement timers (step end, region boundary, path retry, resume after skill, deferred stop, evaluation) are keyed timers of the
	 * work queue, see NpcTimer: a new one replaces the pending one of its key, and a replaced or canceled one never runs.
	 */
	/**
	 * Number of the current movement intent: a new goal, a restart, an abort or a reset counts it up. Delayed movement work does not use it, a keyed
	 * timer that is replaced or canceled never runs. It only lets code that calls out of the movement inside one work queue action (AI events, move
	 * observers, zone checks, the navigation search) notice that a nested call started or ended another intent meanwhile. Used in the work queue only.
	 */
	private long intentNo;

	private static final long MOVE_STEP_PERIOD_MS = Math.round(NpcNavigator.STEP_FACTOR * 1000);
	/**
	 * Milliseconds the walk to a target may keep failing before a fighting NPC gives the target up: the failure time plus 5000.
	 */
	private static final long CHASE_FAIL_LIMIT_MS = 5000;

	public NpcMoveController(Npc owner) {
		super(owner);
		timers = new NpcMoveTimers(owner);
		packets = new NpcMovementPackets(owner, timers);
		stepTracker = new NpcStepTracker(owner, timers, packets, this::commitRegionBoundary);
		goal = new NpcMoveGoal(owner);
		route = new NpcWalkerRoute(owner, goal);
		retry = new NpcNavigationRetry(owner, goal, timers, this::runNavigationRetry);
	}

	/**
	 * Whether movement packets of this NPC are logged (admin command //ai movelog plus //ai log on the NPC).
	 */
	private boolean isMoveLogging() {
		return AILogger.isMoveLogging(owner);
	}

	private void queueStartMove() {
		setInMove(true);
		movementMask = MovementMask.NPC_MOVE_TO_GOAL;
		packets.sendStartMove();
	}

	/**
	 * The stop keeps the heading of the last step; a different heading makes the client start a smooth turn. The packet filter decides whether the
	 * stop is sent, see {@link NpcMovementPackets#sendStop}.
	 */
	private void queueStopMove(Creature creature) {
		settleStanding();
		packets.sendStop(creature);
	}

	/**
	 * The NPC does not move: the state of a stop, without a packet.
	 */
	private void settleStanding() {
		setInMove(false);
		movementMask = MovementMask.IMMEDIATE;
	}

	private void queuePositionSnapshotIfCurrent(long intent, boolean sightedPlayersOnly) {
		if (!isIntentCurrent(intent)) {
			return;
		}
		packets.sendPositionSnapshot(sightedPlayersOnly);
	}

	/**
	 * Pending work of the owner: the work queue of its NPC, see {@link Npc#getWorkQueue()}. Every NPC has one, whatever its AI type.
	 */
	private NpcWorkQueue workQueue() {
		return owner.getWorkQueue();
	}

	/**
	 * Whether the calling thread owns the work queue of the NPC. Every change of the movement state runs inside it. The public methods that change it hand
	 * a call from outside (a script task, a client packet, a skill on the attacker's thread, the work queue of another NPC) to the work queue first.
	 */
	private boolean ownsWorkQueue() {
		return workQueue().isOwnedByCurrentThread();
	}

	/**
	 * Hands a call from outside to the work queue of the NPC. If the work queue is free, the calling thread takes it and the call runs before this returns. If
	 * another thread owns it, the call is queued behind that owner's actions and this returns at once; calls of one thread keep their order. Never waits.
	 */
	private void runInWorkQueue(Runnable call) {
		workQueue().run(call);
	}

	/**
	 * Like {@link #runInWorkQueue} for a call with a result. Returns the result if the call ran before this returns. A queued call returns true: it is
	 * accepted and checks its movement intent itself when it runs. Callers that use the result must run in the work queue of the NPC; from outside the result only
	 * means "accepted".
	 */
	private boolean callInWorkQueue(BooleanSupplier call) {
		Thread caller = Thread.currentThread();
		boolean[] result = {true};
		workQueue().run(() -> {
			boolean value = call.getAsBoolean();
			if (Thread.currentThread() == caller) {
				result[0] = value;
			}
		});
		return result[0];
	}

	/**
	 * Starts one serialized movement evaluation (the {@link NpcTimer#MOVE_EVALUATION} timer, due at once); subsequent evaluations are scheduled at step
	 * and region deadlines. A new intent, an abort or a reset cancels a pending evaluation.
	 */
	public void startMovement() {
		if (!isStarted()) {
			return;
		}
		timers.schedule(NpcTimer.MOVE_EVALUATION, 0, () -> moveToDestination(intentNo));
	}

	/**
	 * Starts a new movement intent: counts {@link #intentNo} up and cancels the delayed work that belonged to the old intent, the pending movement
	 * evaluation and the delayed walk action of the AI ({@link NpcTimer#MOVE_ACTION}: the next route point, the next random point, the start of the way
	 * home). The step timers go with the step, the path retry with {@link NpcNavigationRetry#clear}.
	 *
	 * @return the number of the new intent
	 */
	private long beginIntent() {
		timers.cancel(NpcTimer.MOVE_EVALUATION);
		timers.cancel(NpcTimer.MOVE_ACTION);
		return ++intentNo;
	}

	private boolean isIntentCurrent(long intent) {
		return intent == intentNo;
	}

	/**
	 * Movement state for admin output: whether a walk is running, its destination, the running step and what holds it.
	 */
	public String describeMovementState() {
		long now = System.currentTimeMillis();
		return "started=" + isStarted() + ", inMove=" + isInMove() + ", destination=" + goal.destination() + ", step=" + stepTracker.hasStep()
				+ ", pausedForRestriction=" + pausedForRestriction + ", pausedForSkill=" + pausedForSkill + ", retryPending=" + retry.isRetryPending()
				+ ", retryWaitMs=" + retry.remainingWaitMs(now) + ", canPerformMove=" + owner.canPerformMove();
	}

	/**
	 * Stops an active fight chase at cast start; a movement deadline must not be responsible for noticing the cast later.
	 */
	public void stopForFightCast() {
		if (!ownsWorkQueue()) {
			runInWorkQueue(this::stopForFightCast);
			return;
		}
		if (owner.getAi().getState() == AIState.FIGHT && isStarted()) {
			abortMove();
		}
	}

	/**
	 * Stops the walk while the NPC uses a skill: the walking state does not run while the skill use state is on top.
	 * The destination stays; {@link #resumeAfterSkill} continues the walk from where the NPC stands. Fighting NPCs use {@link #stopForFightCast}.
	 */
	public void pauseForSkill() {
		if (!ownsWorkQueue()) {
			runInWorkQueue(this::pauseForSkill);
			return;
		}
		if (isStarted() && !pausedForSkill) {
			stepTracker.interruptStep();
			pausedForSkill = true;
			if (isInMove()) // no stop packet for an NPC the clients never saw walking
			{
				queueStopMove(owner);
			}
		}
	}

	/**
	 * Continues a walk that {@link #pauseForSkill} stopped, once the skill animation is over too (like fighting NPCs, which wait for cast and animation).
	 * Does nothing if the walk was not paused.
	 */
	public void resumeAfterSkill() {
		if (!ownsWorkQueue()) {
			runInWorkQueue(this::resumeAfterSkill);
			return;
		}
		long waitMs = owner.getGameStats().getAnimationEnd() - System.currentTimeMillis();
		boolean resume;
		if (!pausedForSkill) {
			return;
		}
		if (waitMs > 0) {
			timers.schedule(NpcTimer.SKILL_RESUME, waitMs, this::resumeAfterSkill);
			return;
		}
		timers.cancel(NpcTimer.SKILL_RESUME);
		pausedForSkill = false;
		resume = true;
		if (resume && isStarted()) {
			onMovementRestrictionChanged();
		}
	}

	private void runNavigationRetry() {
		boolean retryBlocked;
		long intent;
		intent = intentNo;
		if (!isStarted()) {
			return;
		}
		if (owner.isDead() || !owner.isSpawned()) {
			retry.clear();
			return;
		}
		if (!retry.hasFailedGoal()) {
			retry.clear();
			return;
		}
		if (retry.isBeforeRetryTime()) {
			retry.scheduleAtDeadline();
			return;
		}
		retryBlocked = (owner.isCasting() && owner.getAi().isInState(AIState.FIGHT))
				|| (!owner.getAi().isInState(AIState.FIGHT) && ((owner.getAi() instanceof NpcAI npcAI && npcAI.isUsingSkill())
				|| owner.getGameStats().getAnimationEnd() > System.currentTimeMillis()))
				|| (owner.getAi().isInState(AIState.FIGHT) && owner.getGameStats().getAnimationEnd() > System.currentTimeMillis())
				|| !owner.canPerformMove()
				|| timers.isPending(NpcTimer.RESTRICTION_RECOVERY);
		if (retryBlocked) {
			retry.schedule(NpcNavigationRetry.RETRY_DELAY_MS);
			return;
		}
		pausedForRestriction = false;
		pausedForSkill = false;
		try {
			navigationTick(intent);
		} catch (RuntimeException e) {
			log.error("Navigation retry of {} failed", owner, e);
			if (isIntentCurrent(intent) && isStarted() && owner.isSpawned() && !owner.isDead()
					&& !stepTracker.hasStep() && !retry.isRetryPending()) {
				retry.recordFailedGoal();
				retry.schedule(NpcNavigationRetry.RETRY_DELAY_MS);
			}
		}
	}

	/**
	 * Checks arrival at the deadline of the exact movement step that scheduled this callback.
	 * The check of the AI may itself start a cast and switch the NPC to FIGHT (a script's isDestinationReached does so); the arrival still completes.
	 * A cast that was running before the check made the walk STALE already, so a fighting NPC that casts gets no arrival.
	 */
	private ArrivalCheck checkAndNotifyArrival(int expectedStepNo, long intent) {
		if (!isIntentCurrent(intent) || stepTracker.number() != expectedStepNo || !stepTracker.hasStep()
				|| !owner.isSpawned() || owner.isDead() || !isStarted() || !owner.canPerformMove() || isFightMovementBlockedByCast()) {
			return ArrivalCheck.STALE;
		}
		boolean fightBeforeCheck = owner.getAi().isInState(AIState.FIGHT);
		if (!owner.getAi().isDestinationReached()) {
			return ArrivalCheck.NOT_REACHED;
		}
		if (!isIntentCurrent(intent) || stepTracker.number() != expectedStepNo || !stepTracker.hasStep()
				|| !owner.isSpawned() || owner.isDead() || !isStarted() || !owner.canPerformMove()) {
			return ArrivalCheck.STALE;
		}
		if (!stepTracker.movedExternally()) {
			stepTracker.settleOnStep();
		}
		giveUpTracker.forgetUnreachableTarget();
		notifyArrived(fightBeforeCheck);
		if (isIntentCurrent(intent) && stepTracker.isRunning(expectedStepNo)) {
			stepTracker.interruptStep(); // the AI kept the walk: the arrived step ends here, without a stop, so the next order starts from here
		}
		ZoneUpdateService.getInstance().add(owner);
		return ArrivalCheck.ARRIVED;
	}

	/**
	 * Sends the arrival to the AI. A fight that the arrival check itself started has no planned attack yet, so the combat decision is requested here; it waits
	 * for the end of the cast animation. A fight that was on before the check plans its attacks itself and requests nothing.
	 *
	 * @param fightBeforeCheck whether the NPC fought before its arrival check ran
	 */
	private void notifyArrived(boolean fightBeforeCheck) {
		owner.getAi().onGeneralEvent(AIEventType.MOVE_ARRIVED);
		if (!fightBeforeCheck && owner.getAi() instanceof NpcAI npcAI && npcAI.isInState(AIState.FIGHT)) {
			npcAI.requestCombatAction();
		}
	}

	/**
	 * Whether the NPC sees its chase target from where it stands, see {@link AI#isDestinationReached}.
	 */
	public boolean canSeeChaseTarget(VisibleObject target) {
		return GeoService.getInstance().canSee(owner, target);
	}

	private boolean isFightMovementBlockedByCast() {
		return owner.getAi().isInState(AIState.FIGHT)
				&& (owner.isCasting() || owner.getGameStats().getAnimationEnd() > System.currentTimeMillis());
	}

	/**
	 * Move to current target
	 */
	public void moveToTargetObject() {
		if (!ownsWorkQueue()) {
			runInWorkQueue(this::moveToTargetObject);
			return;
		}
		startChase();
	}

	/**
	 * Starts the chase of the chase target, or starts it again when it waits for nothing.
	 *
	 * @return true if the chase started or started again
	 */
	private boolean startChase() {
		boolean startedMoving;
		boolean restarted = false;
		startedMoving = setStarted(true);
		// a walk that is started but has no running step, no retry and no pause waits for nothing: nothing would wake it, so it starts again
		restarted = !startedMoving && isStarted() && !stepTracker.hasStep() && !retry.isRetryPending() && !pausedForRestriction && !pausedForSkill;
		if (startedMoving || restarted) {
			beginIntent();
			goal.setDestination(Destination.TARGET_OBJECT);
			retry.clear();
		}
		if (startedMoving || restarted) {
			if (owner.getAi().isLogging()) {
				AILogger.moveinfo(owner, restarted ? "MC: moveToTarget restarted" : "MC: moveToTarget started");
			}
			updateLastMove();
			owner.getController().onStartMove();
		}
		return startedMoving || restarted;
	}

	/**
	 * Invalidates pending work for an active chase before the NPC's target field changes.
	 */
	public TargetChangePreparation prepareForTargetChange() {
		if (goal.destination() != Destination.TARGET_OBJECT) {
			return new TargetChangePreparation(-1);
		}
		long preparedIntent = beginIntent();
		retry.clear();
		if (stepTracker.hasStep()) {
			try {
				if (!stepTracker.movedExternally()) {
					stepTracker.settleOnStep();
				}
			} catch (RuntimeException e) {
				log.error("Settling {} before its target changed failed", owner, e);
			} finally {
				stepTracker.dropStep();
			}
		}
		return new TargetChangePreparation(preparedIntent);
	}

	/**
	 * Starts a fresh movement intent after the AI has installed the accepted target. Nothing happens if another intent began after
	 * {@link #prepareForTargetChange}: the AI calls both in one action, but commits the target in between.
	 */
	public void onTargetChanged(TargetChangePreparation preparation, VisibleObject expectedTarget) {
		if (!ownsWorkQueue()) {
			runInWorkQueue(() -> onTargetChanged(preparation, expectedTarget));
			return;
		}
		if (preparation.intent() < 0) {
			return;
		}
		if (!isStarted() || goal.destination() != Destination.TARGET_OBJECT
				|| !isIntentCurrent(preparation.intent())
				|| !owner.isSpawned() || owner.isDead() || owner.getAi().getState() != AIState.FIGHT
				|| !(expectedTarget instanceof Creature target) || owner.getChaseTarget() != expectedTarget
				|| target.isDead() || !target.isSpawned()) {
			return;
		}
		beginIntent();
		retry.clear();
		updateLastMove();
		startMovement();
	}

	public boolean moveToPoint(float x, float y, float z) {
		return moveToPoint(x, y, z, false);
	}

	/**
	 * Walks to the point in place of the walk that runs: the walk of a flight from a flying target (NpcFleeState). Unlike
	 * {@link #moveToPoint}, a walk towards a target object (the chase of the fight) or towards a forced point is taken over. The running step of the walk is
	 * settled and dropped, and the walk to the point starts a new intent, so its movement packet follows the last position of the chase at once, without a
	 * stop packet in between and without another chase step. A taken-over walk always runs.
	 *
	 * @return true, the walk to the point runs
	 */
	public boolean takeOverWithPoint(float x, float y, float z) {
		return moveToPoint(x, y, z, true);
	}

	private boolean moveToPoint(float x, float y, float z, boolean takeOver) {
		if (!ownsWorkQueue()) {
			return callInWorkQueue(() -> moveToPoint(x, y, z, takeOver));
		}
		boolean startedMoving;
		boolean changedIntent;
		startedMoving = setStarted(true);
		if (!isStarted()) {
			return false;
		}
		if (!startedMoving && !takeOver && goal.destination() != Destination.POINT) {
			return false;
		}
		changedIntent = takeOver || startedMoving || goal.destination() != Destination.POINT || !goal.isPoint(x, y, z);
		if (changedIntent) {
			beginIntent();
			retry.clear();
			if (stepTracker.hasStep()) {
				if (!stepTracker.movedExternally()) {
					stepTracker.settleOnStep();
				}
				stepTracker.dropStep();
			}
			giveUpTracker.resetPartialPaths();
		}
		goal.setDestination(Destination.POINT);
		goal.setPoint(x, y, z);
		if (owner.getAi().isLogging()) {
			AILogger.moveinfo(owner, "MC: moveToPoint (startedMoving=" + startedMoving + ")");
		}
		updateLastMove();
		if (startedMoving) {
			owner.getController().onStartMove();
		} else if (changedIntent) {
			startMovement();
		}
		return true;
	}

	/**
	 * Walks to the point unless a walk already runs.
	 *
	 * @return true if the walk started
	 */
	public boolean forcedMoveToPoint(float x, float y, float z) {
		if (!ownsWorkQueue()) {
			return callInWorkQueue(() -> forcedMoveToPoint(x, y, z));
		}
		boolean startedMoving;
		startedMoving = setStarted(true);
		if (startedMoving) {
			beginIntent();
			retry.clear();
			if (owner.getAi().isLogging()) {
				AILogger.moveinfo(owner, "MC: forcedMoveToPoint started");
			}
			goal.setDestination(Destination.FORCED_POINT);
			goal.setPoint(x, y, z);
		}
		if (startedMoving) {
			updateLastMove();
			owner.getController().onStartMove();
		}
		return startedMoving;
	}

	/**
	 * Walks to the point of the current route step unless a walk already runs.
	 *
	 * @return true if the walk started
	 */
	public boolean moveToNextPoint() {
		if (!ownsWorkQueue()) {
			return callInWorkQueue(this::moveToNextPoint);
		}
		boolean startedMoving;
		startedMoving = setStarted(true);
		if (startedMoving) {
			beginIntent();
			retry.clear();
			if (owner.getAi().isLogging()) {
				AILogger.moveinfo(owner, "MC: moveToNextPoint started");
			}
			goal.setDestination(Destination.POINT);
		}
		if (startedMoving) {
			updateLastMove();
			owner.getController().onStartMove();
		}
		return startedMoving;
	}

	@Override
	public void moveToDestination() {
		if (!ownsWorkQueue()) {
			runInWorkQueue(this::moveToDestination);
			return;
		}
		moveToDestination(intentNo);
	}

	/**
	 * Revalidates an active movement intent after a movement restriction changed (the {@link NpcTimer#MOVE_EVALUATION} timer, due at once). Callable
	 * from any thread, it only schedules.
	 */
	public void onMovementRestrictionChanged() {
		timers.schedule(NpcTimer.MOVE_EVALUATION, 0, () -> {
			if (!owner.isSpawned() || owner.isDead()) {
				return;
			}
			if (!isStarted()) {
				return;
			}
			moveToDestination(intentNo);
		});
	}

	private void moveToDestination(long intent) {
		if (!isIntentCurrent(intent)) {
			return;
		}
		if (isMoveLogging()) {
			AILogger.moveinfo(owner, "moveToDestination destination: " + goal.destination());
		}
		if (!canStartMove()) {
			abortMove();
			return;
		}
		if (owner.getAi().isInState(AIState.FIGHT)
				&& (owner.isCasting() || owner.getGameStats().getAnimationEnd() > System.currentTimeMillis())) {
			// A fighting NPC stands still during its cast and the remaining skill animation.
			abortMove();
			return;
		}
		if (!owner.getAi().isInState(AIState.FIGHT)
				&& ((owner.getAi() instanceof NpcAI npcAI && npcAI.isUsingSkill()) || owner.getGameStats().getAnimationEnd() > System.currentTimeMillis())) {
			pauseForSkill(); // a walking NPC stands still while it uses a skill and plays its animation, and continues afterwards
			if (!(owner.getAi() instanceof NpcAI npcAI && npcAI.isUsingSkill())) {
				resumeAfterSkill(); // only the animation is left: resumeAfterSkill waits for its end
			}
			return;
		}
		if (!owner.canPerformMove()) {
			if (isMoveLogging()) {
				AILogger.moveinfo(owner, "moveToDestination can't perform move: " + packets.describeMovementBlock());
			}
			stopForRestriction(intent);
			return;
		}
		if (timers.isPending(NpcTimer.RESTRICTION_RECOVERY)) {
			return; // the pause after a restriction ended; its timer evaluates the movement again
		}
		boolean useNavigation = navigationApplies();
		boolean startedMoving = false;
		pausedForRestriction = false;
		pausedForSkill = false;
		if (isIntentCurrent(intent)
				&& setStarted(true)) {
			startedMoving = true;
			if (useNavigation || isWalkStage()) {
				// there is no separate start packet: the packet of the first step is the start (also for a walk stage)
				setInMove(true);
			} else {
				queueStartMove();
			}
		}
		if (startedMoving) {
			updateLastMoveIfCurrent(intent);
		}

		if (useNavigation) {
			navigationTick(intent);
			updateLastMoveIfCurrent(intent);
			return;
		}
		if (!goal.prepare(false)) {
			return;
		}
		if (!isIntentCurrent(intent)) {
			return;
		}
		moveToLocation(goal.pointX(), goal.pointY(), goal.pointZ(), null, intent, false);
		reportStandstill(intent);
		updateLastMoveIfCurrent(intent);
	}

	/**
	 * Stops the walk because the NPC cannot move now (rooted, stunned, asleep, ...): the running step ends where the NPC stands, the stop is sent once and
	 * the walk waits for the movement evaluation that follows the end of the restriction.
	 */
	private void stopForRestriction(long intent) {
		if (!isIntentCurrent(intent) || !isStarted()) {
			return;
		}
		boolean hadStep = stepTracker.hasStep();
		stepTracker.interruptStep();
		if (!pausedForRestriction || hadStep) {
			pausedForRestriction = true;
			queueStopMove(owner);
			updateLastMoveIfCurrent(intent);
		}
		if (owner.getAi() instanceof NpcAI npcAI && npcAI.pendingGiveUp() != null) {
			npcAI.requestCombatAction(); // no step end follows now: the decision runs the pending give-up
		}
	}

	private void updateLastMoveIfCurrent(long intent) {
		if (isIntentCurrent(intent)) {
			updateLastMove();
		}
	}

	/**
	 * Starts the next navigation step when there is no current step. A running step's position is calculated when queried, so it needs no polling.
	 */
	private void navigationTick(long intent) {
		int expectedStepNo;
		if (intent != intentNo) {
			return;
		}
		if (stepTracker.hasStep()) {
			if (!stepTracker.movedExternally() && timers.isPending(NpcTimer.STEP_END)) {
				return; // the step runs: the position is computed when it is read, nothing to do here
			}
			stepTracker.interruptStep(); // moved from outside, or the step is over without a step end: the next step starts where the NPC is now
		}
		if (retry.isWaiting()) {
			return; // the last navigation to this goal failed: the next search waits one step
		}
		retry.clear();
		expectedStepNo = stepTracker.number();
		advanceStep(expectedStepNo, intent);
	}

	/**
	 * Runs when the {@link NpcTimer#STEP_END} timer of the running step fires. The step and the intent are read here; a step that was replaced or dropped
	 * has no pending timer anymore. They are compared again after each call out of the movement.
	 */
	private void onStepDue() {
		int dueStepNo;
		long intent;
		dueStepNo = stepTracker.number();
		intent = intentNo;
		try {
			if (isIntentCurrent(intent) && stepTracker.isRunning(dueStepNo) && isFightMovementBlockedByCast()) {
				// a fighting NPC that attacked during its step stops at the step end and stands until its attack animation is over;
				// then the chase starts again (SimpleAttackManager)
				abortMove();
				return;
			}
			if (isIntentCurrent(intent) && stepTracker.isRunning(dueStepNo) && !owner.canPerformMove()) {
				stopForRestriction(intent); // the step ends here; the evaluation after the end of the restriction starts the next one
				return;
			}
			ArrivalCheck arrival = checkAndNotifyArrival(dueStepNo, intent);
			if (arrival != ArrivalCheck.NOT_REACHED) {
				return; // an arrived NPC is already queued for its zone update by checkAndNotifyArrival
			}
			// a pending give-up (a chase target that went into hide, or a chase time that ran out) runs at this step end, before another step starts; a give-up stops the walk
			if (isIntentCurrent(intent) && stepTracker.isRunning(dueStepNo) && owner.getAi() instanceof NpcAI npcAI && AttackManager.runDeferredGiveUp(npcAI)) {
				return;
			}
			// the decision of the attack state at every step end: a chase target that flies out of reach makes the NPC flee from this step end.
			// The chase step is settled and dropped here, so no further chase step starts; the flight's first step moves on without a stop packet.
			// A flight that began during this step is ended here too: its first flee step is due at this step end
			if (isIntentCurrent(intent) && stepTracker.isRunning(dueStepNo) && goal.destination() == Destination.TARGET_OBJECT
					&& owner.getAi() instanceof NpcAI npcAI && AttackManager.flightAtChaseStepEnd(npcAI)) {
				stepTracker.interruptStep();
				return;
			}
			advanceStep(dueStepNo, intent);
			if (isIntentCurrent(intent)) {
				owner.getController().updateZone();
				if (isIntentCurrent(intent)) {
					owner.getAi().onGeneralEvent(AIEventType.MOVE_VALIDATE);
				}
			}
		} catch (RuntimeException e) {
			log.error("Movement step of {} failed", owner, e);
		}
	}

	/**
	 * Ends the running step and starts the next one, or stops the NPC when no next step is ready. The stored position first becomes the position that the
	 * running step gives for this moment. Then the navigation runs and may start a new step through {@link #beginStep}. Packets are sent when the step state is complete:
	 * the movement packet of a new step, or the stop packet when the walk ends.
	 *
	 * @param expectedStepNo the step number that must still be current, otherwise nothing happens
	 */
	private void advanceStep(int expectedStepNo, long intent) {
		boolean newStepStarted;
		boolean stopNeeded;
		boolean giveUp;
		boolean giveUpTarget;
		boolean tellArrivedHome;
		boolean standingStill;
		if (stepTracker.number() != expectedStepNo || intent != intentNo
				|| !owner.isSpawned() || owner.isDead() || !isStarted()) {
			return;
		}
		if (stepTracker.hasStep() && !owner.canPerformMove()) {
			stopForRestriction(intent);
			return;
		}
		if (stepTracker.hasStep() && stepTracker.movedExternally()) {
			stepTracker.dropStep(); // the NPC was moved from outside: the next step starts where it is now
		}
		boolean hadStep = stepTracker.hasStep();
		if (hadStep) {
			stepTracker.settleOnStep();
			stepTracker.clearKeepingNumber();
		}
		Graph graph = applicableNavigationGraph();
		if (goal.prepare(graph != null)) {
			stepTracker.setStageContinuesStep(hadStep);
			try {
				moveToLocation(goal.pointX(), goal.pointY(), goal.pointZ(), graph, intent, true);
			} finally {
				stepTracker.setStageContinuesStep(false);
			}
		}
		newStepStarted = stepTracker.hasStep();
		stopNeeded = hadStep && !newStepStarted && isStarted();
		MoveSignal signal = giveUpTracker.take();
		giveUp = signal == MoveSignal.POINT_UNREACHABLE;
		tellArrivedHome = signal == MoveSignal.ARRIVED_HOME;
		giveUpTarget = signal == MoveSignal.CHASE_FAILED;
		// no new step: the walk stands still, so reportStandstill reports its arrival or searches again after one step
		standingStill = !newStepStarted && !giveUpTarget && !giveUp && !tellArrivedHome && isStarted() && !stepTracker.hasStep();
		if (!giveUpTarget && !giveUp && !tellArrivedHome) {
			if (!newStepStarted && stopNeeded) {
				queueStopMove(owner);
			}
		}
		if (giveUpTarget && isIntentCurrent(intent)) {
			if (owner.getAi().getState() == AIState.FIGHT) {
				if (owner.getAi().isLogging()) {
					AILogger.moveinfo(owner, "no way to the target for more than " + CHASE_FAIL_LIMIT_MS + " ms: target given up");
				}
				if (owner.getAi() instanceof NpcAI npcAI) {
					npcAI.giveUpTarget();
				}
			}
		} else if (giveUp && isIntentCurrent(intent)) {
			giveUpPoint(intent);
		} else if (tellArrivedHome && isIntentCurrent(intent)) {
			if (owner.getAi() instanceof NpcAI npcAI && owner.getAi().getState() == AIState.RETURNING) {
				TargetEventHandler.onTargetReached(npcAI);
			}
		} else if (standingStill) {
			reportStandstill(intent);
		}
	}

	/**
	 * A walk that runs but has no step: the NPC stands at its goal or the movement stopped short of it. Only a running step reports arrival at its
	 * end, so this reports arrival here, or searches again after one step, instead of standing forever.
	 */
	private void reportStandstill(long intent) {
		if (!isIntentCurrent(intent) || !owner.canPerformMove()) {
			return;
		}
		if (isFightMovementBlockedByCast()) {
			// like onStepDue: the walk stops and stands until the attack animation is over, so the next moveToTargetObjectIfCurrent starts it again
			abortMove();
			return;
		}
		boolean stillStanding;
		stillStanding = isStarted() && !stepTracker.hasStep() && !retry.isRetryPending() && !pausedForRestriction && !pausedForSkill;
		if (!stillStanding) {
			return;
		}
		boolean fightBeforeCheck = owner.getAi().isInState(AIState.FIGHT);
		if (owner.getAi().isDestinationReached()) {
			giveUpTracker.forgetUnreachableTarget();
			notifyArrived(fightBeforeCheck);
			ZoneUpdateService.getInstance().add(owner);
			return;
		}
		if (NpcNavigator.isTooSlowToStep(owner.getGameStats().getMovementSpeedFloat())) {
			// too slow for one step: the walk waits for its speed and searches again after one step, without counting a failed retry
			if (!retry.isRetryPending()) {
				retry.recordFailedGoal();
				retry.schedule(NpcNavigationRetry.RETRY_DELAY_MS);
			}
			return;
		}
		// the navigation stopped, but the AI does not count the goal as reached: after too many retries without a step the walk gives up the goal,
		// otherwise the goal is recorded like a failed search, so the retry searches again after one step
		boolean giveUp;
		Destination goalKind;
		goalKind = goal.destination();
		giveUp = giveUpTracker.countStandstillRetryExceedsLimit();
		if (!giveUp && isIntentCurrent(intent) && isStarted() && !stepTracker.hasStep() && !retry.isRetryPending()) {
			retry.recordFailedGoal();
			retry.schedule(NpcNavigationRetry.RETRY_DELAY_MS);
		}
		if (giveUp && isIntentCurrent(intent)) {
			giveUpStandstill(intent, goalKind);
		}
	}

	/**
	 * Ends a walk whose goal the AI does not count as reached, after {@link NpcGiveUpTracker#MAX_ATTEMPTS_IN_A_ROW} retries without a step. A point walk ends as
	 * {@link #giveUpPoint} decides. A chase ends and the AI decides again: a fighting NPC requests its combat action, which measures the range and chases
	 * again or attacks. The caller checked that the intent is current.
	 */
	private void giveUpStandstill(long intent, Destination goalKind) {
		if (owner.getAi().isLogging()) {
			AILogger.moveinfo(owner, "standstill without reaching the goal: " + goalKind + " given up after " + NpcGiveUpTracker.MAX_ATTEMPTS_IN_A_ROW + " retries");
		}
		if (goalKind == Destination.TARGET_OBJECT) {
			VisibleObject target = owner.getChaseTarget();
			boolean hopeless = giveUpTracker.recordChaseGiveUp(target);
			abortMove();
			if (hopeless && owner.getAi().getState() == AIState.FIGHT) {
				if (owner.getAi().isLogging()) {
					AILogger.moveinfo(owner, "chase target unreachable, giving up the target");
				}
				if (owner.getAi() instanceof NpcAI npcAI) {
					npcAI.giveUpTarget();
				}
			} else if (owner.getAi() instanceof NpcAI npcAI && owner.getAi().getState() == AIState.FIGHT) {
				npcAI.requestCombatAction();
			}
		} else {
			giveUpPoint(intent);
		}
	}

	/**
	 * Runs when the {@link NpcTimer#REGION_BOUNDARY} timer of the running step fires: stores the position where the step crosses into the next world
	 * region.
	 */
	private void commitRegionBoundary() {
		boolean committed = false;
		long intent;
		intent = intentNo;
		if (!stepTracker.hasStep() || !owner.isSpawned() || owner.isDead() || !isStarted()) {
			return;
		}
		if (stepTracker.movedExternally()) {
			return;
		}
		MoveStep running = stepTracker.current();
		int runningNo = stepTracker.number();
		long now = System.currentTimeMillis();
		float[] position = running.positionAt(now);
		World.getInstance().updatePositionByOwnMovement(owner, position[0], position[1], position[2], running.heading(), false);
		stepTracker.markPositionCommitted();
		// the step number, not the instance: a speed change in between replaces the instance but keeps the number
		committed = isIntentCurrent(intent) && stepTracker.isRunning(runningNo);
		if (committed) {
			stepTracker.scheduleNextRegionBoundary(stepTracker.current());
		}
		if (committed) {
			owner.getController().updateZone();
			if (isIntentCurrent(intent)) {
				owner.getAi().onGeneralEvent(AIEventType.MOVE_VALIDATE);
			}
		}
	}

	public float currentX() {
		return stepTracker.currentX();
	}

	public float currentY() {
		return stepTracker.currentY();
	}

	public float currentZ() {
		return stepTracker.currentZ();
	}

	public float[] currentPosition() {
		return stepTracker.currentPosition();
	}

	public float[][] currentWalkCurve() {
		return stepTracker.currentWalkCurve();
	}

	boolean isStepCurved() {
		return stepTracker.isStepCurved();
	}

	/**
	 * Starts a step. The world stores the last committed position and the public NPC coordinates are interpolated from this step. World-region
	 * crossings and the step end each have their own deadline.
	 * The look point and the movement mask are set for the movement packet, and the due task is scheduled.
	 */
	void beginStep(MoveStep next) {
		beginStep(next, null);
	}

	void beginStep(MoveStep next, StoredPath remainingPath) {
		byte previousHeading = owner.getHeading(); // the heading the clients have before this step, the stored heading is not yet changed
		heading = next.heading();
		stepTracker.start(next);
		setInMove(true);
		giveUpTracker.resetStandstillRetries(); // a step started: the walk makes progress
		packets.dropDeferredStop(); // the step moves the NPC on, so the stop of an aborted walk is no longer owed
		stepTracker.markPositionCommitted();
		owner.getPosition().setH(heading);
		float[] look = next.look();
		setNewDirection(look[0], look[1], look[2]);
		movementMask = next.mask();
		// a random walk stage (mask 0xE4, not flying) sends the heading before the step: the client turns along its arc from its current heading
		boolean randomWalkArc = (next.mask() & MovementMask.NPC_ROTATE_MOVE_TO_GOAL) == MovementMask.NPC_ROTATE_MOVE_TO_GOAL && !owner.isFlying();
		byte packetHeading = randomWalkArc ? previousHeading : next.heading();
		packets.sendStepStart(next, packetHeading, remainingPath);
		long delayMs = Math.max(0L, next.dueMs() - System.currentTimeMillis());
		timers.schedule(NpcTimer.STEP_END, delayMs, this::onStepDue);
		stepTracker.scheduleNextRegionBoundary(next);
	}

	/**
	 * Runs when the movement speed of the NPC changed (a slow or snare, a haste, or the end of one). A running long step (the way home, a walk stage) is
	 * recomputed from this moment: the distance walked so far stays, the rest is walked at the new speed and the step end moves to the new due time. No
	 * movement packet is sent, the client computes the new speed itself. A short combat step keeps its due time, the new speed applies from the next step.
	 */
	public void onSpeedChanged() {
		if (!ownsWorkQueue()) {
			runInWorkQueue(this::onSpeedChanged);
			return;
		}
		if (!stepTracker.hasStep() || stepTracker.movedExternally()) {
			return;
		}
		MoveStep running = stepTracker.current();
		long now = System.currentTimeMillis();
		MoveStep changed = running.atSpeedFrom(now, owner.getGameStats().getMovementSpeedFloat());
		if (changed == running) {
			return;
		}
		stepTracker.replaceKeepingNumber(changed);
		timers.schedule(NpcTimer.STEP_END, Math.max(0L, changed.dueMs() - now), this::onStepDue);
		stepTracker.scheduleNextRegionBoundary(changed);
	}

	/**
	 * @param fromAdvanceStep true when {@link #advanceStep} calls this: it then dispatches the arrival at home itself
	 */
	private void moveToLocation(float targetX, float targetY, float targetZ, Graph graph, long intent, boolean fromAdvanceStep) {
		if (!isIntentCurrent(intent)) {
			return;
		}
		boolean reachedHome = applyMoveToLocation(targetX, targetY, targetZ, graph, intent);
		if (fromAdvanceStep && reachedHome) {
			giveUpTracker.markArrivedHome(); // advanceStep dispatches this when its step state is complete
			reachedHome = false;
		}
		if (reachedHome && isIntentCurrent(intent) && owner.getAi() instanceof NpcAI npcAI) {
			TargetEventHandler.onTargetReached(npcAI);
		}
	}

	/**
	 * Whether the movement packet carries the end of the step as goal: the combat run (weapon drawn) and the walk home. Otherwise
	 * the packet carries the far look point.
	 */
	boolean sendsStepEndAsGoal() {
		return owner.isInState(CreatureState.WEAPON_EQUIPPED) || (owner.getAi() instanceof NpcAI npcAI && npcAI.isReturningHome());
	}

	/**
	 * Applies one non-navigation position update or navigation step.
	 */
	private boolean applyMoveToLocation(float targetX, float targetY, float targetZ, Graph graph, long intent) {
		if (isMoveLogging()) {
			AILogger.moveinfo(owner, "OLD targetDestX: " + targetDestX + " targetDestY: " + targetDestY + " targetDestZ " + targetDestZ);
		}

		// to prevent broken walkers in case of activating/deactivating zones
		if (targetX == 0 && targetY == 0) {
			targetX = owner.getSpawn().getX();
			targetY = owner.getSpawn().getY();
			targetZ = owner.getSpawn().getZ();
			resetMovementMask();
		}

		if (graph != null) {
			moveWithNavigation(graph, targetX, targetY, targetZ);
			return false;
		}

		if (!isIntentCurrent(intent)) {
			return false;
		}
		float ownerX = owner.getX();
		float ownerY = owner.getY();
		float ownerZ = owner.getZ();
		if (targetX != targetDestX || targetY != targetDestY) {
			heading = PositionUtil.getHeadingTowards(ownerX, ownerY, targetX, targetY);
		}

		targetDestX = targetX;
		targetDestY = targetY;
		targetDestZ = targetZ;

		if (isMoveLogging()) {
			AILogger.moveinfo(owner, "ownerX=" + ownerX + " ownerY=" + ownerY + " ownerZ=" + ownerZ);
			AILogger.moveinfo(owner, "targetDestX: " + targetDestX + " targetDestY: " + targetDestY + " targetDestZ " + targetDestZ);
		}

		float currentSpeed = owner.getGameStats().getMovementSpeedFloat();
		float dist = (float) PositionUtil.getDistance(ownerX, ownerY, ownerZ, targetX, targetY, targetZ);
		if (NpcMoveGoal.isOnPoint(owner.isFlying(), ownerX, ownerY, ownerZ, targetX, targetY, targetZ)) {
			if (owner.getAi().getState() == AIState.RETURNING) {
				if (owner.getAi().isLogging()) {
					AILogger.moveinfo(owner, "State RETURNING: abort move");
				}
				return true;
			}
			return false;
		}

		if (currentSpeed <= 0 || !isIntentCurrent(intent)) {
			return false;
		}
		long now = System.currentTimeMillis();
		// the way home and a walk stage are one straight stage to its goal, one packet;
		// other walks take steps of one step period
		boolean walkStage = isWalkStage();
		float stepDistance = owner.getAi().getState() == AIState.RETURNING || walkStage ? dist : Math.min(dist, currentSpeed * MOVE_STEP_PERIOD_MS / 1000f);
		float fraction = stepDistance / dist;
		float endX = ownerX + (targetDestX - ownerX) * fraction;
		float endY = ownerY + (targetDestY - ownerY) * fraction;
		float endZ = ownerZ + (targetDestZ - ownerZ) * fraction;
		if (GeoDataConfig.GEO_NPC_MOVE && GeoDataConfig.MODE == Mode.ON && owner.getAi().getSubState() != AISubState.WALK_PATH
				&& owner.getAi().getState() != AIState.RETURNING && owner.getGameStats().getNextGeoZUpdate() < now
				&& (owner.getSpawn().getX() != targetDestX || owner.getSpawn().getY() != targetDestY || owner.getSpawn().getZ() != targetDestZ)) {
			float geoZ = GeoService.getInstance().getZ(owner.getWorldId(), endX, endY, endZ + 2, Math.min(endZ, ownerZ) - 2, owner.getInstanceId());
			if (!Float.isNaN(geoZ)) {
				endZ = geoZ;
			}
			owner.getGameStats().setNextGeoZUpdate(now + 1000);
		}
		int durationMs = Math.max(1, (int) Math.ceil(stepDistance / currentSpeed * 1000));
		float[] start = {ownerX, ownerY, ownerZ};
		float[] end = {endX, endY, endZ};
		// a random walk stage that starts from standing and turns more than 12 degrees walks an arc first; its duration is the arc length
		ArcPath arc = walkStage && isRandomWalkStage() && startsFromStanding() ? NpcNavigator.randomWalkArcOrNull(owner, start, end, heading) : null;
		if (arc != null) {
			durationMs = Math.max(1, (int) Math.ceil(arc.totalLength() / currentSpeed * 1000));
		}
		boolean turn = !isRandomWalkStage() && NpcNavigator.turnTakesPenalty(owner, start, end, heading);
		byte newMask = walkStage ? stageMask(turn, arc != null) : stepMask(turn);
		float[] look = sendsStepEndAsGoal() ? end : new float[]{targetDestX, targetDestY, targetDestZ};
		beginStep(new MoveStep(start, end, look, heading, newMask, NpcNavigator.startMsFor(turn), durationMs, currentSpeed, arc));
		return false;
	}

	/**
	 * Whether the NPC walks a stage of its random or route walk: one straight step to the stage end, one movement packet per stage and no
	 * start packet before it. Flying NPCs keep their steps.
	 */
	private boolean isWalkStage() {
		return !owner.isFlying() && owner.getAi().isInState(AIState.WALKING);
	}

	/**
	 * Whether the walk stage is one of the random walk (see isWalkStage). It has no turn penalty and never the 0x02 bit. A random walk stage with an
	 * arc has mask 0xE4, one without has 0xE0 (see {@link #stageMask}).
	 */
	boolean isRandomWalkStage() {
		return isWalkStage() && owner.getAi().isInSubState(AISubState.WALK_RANDOM);
	}

	boolean startsFromStanding() {
		return stepTracker.startsFromStanding();
	}

	/**
	 * Mask of a walk stage: 0xE0 on a random walk stage (0xE4 when the stage walks an arc, see {@link MovementMask#NPC_ROTATE_MOVE_TO_GOAL}),
	 * 0xE8 on a route walk, 0xEA when the route stage turns (see {@link MovementMask}). Other steps keep the start mask of
	 * {@link NpcNavigator#startMask}.
	 *
	 * @param turn whether the stage turns first (route walks only)
	 * @param arc  whether the stage walks an arc (random walk only)
	 */
	byte stageMask(boolean turn, boolean arc) {
		if (isRandomWalkStage()) {
			return arc ? MovementMask.NPC_ROTATE_MOVE_TO_GOAL : MovementMask.NPC_MOVE_TO_GOAL;
		}
		if (isWalkStage()) {
			return turn ? MovementMask.NPC_TURN_MOVE_TO_GOAL_AND_CONTINUE : MovementMask.NPC_MOVE_TO_GOAL_AND_CONTINUE;
		}
		return stepMask(turn);
	}

	/**
	 * Navigation applies when the switch is on and the NPC's world has a navigation graph; a flying NPC is included (see
	 * {@link #applicableNavigationGraph}). A walker keeps its own
	 * waypoints while it walks its route (the navigation does not cover them), but everything else it does (chasing a target, returning home,
	 * following) uses the navigation like the NPCs without a route: a walker that is attacked must not walk through walls. Otherwise the
	 * straight-line movement runs as before.
	 */
	public boolean navigationApplies() {
		return applicableNavigationGraph() != null;
	}

	/**
	 * The navigation graph of the NPC's world, or null when navigation does not apply. A flying NPC uses the navigator too, but only its flight
	 * rules: a straight path to the goal, or the free-flight block of a chase (see {@link NpcNavigator}), never a graph search.
	 */
	private Graph applicableNavigationGraph() {
		if (!GeoDataConfig.NAVIGATION_ENABLE) {
			return null;
		}
		boolean walker = route.getWalkerTemplate() != null || owner.getWalkerGroup() != null;
		if (walker && owner.getAi().getState() == AIState.WALKING) {
			return null;
		}
		return navigationGraph();
	}

	/**
	 * Goal of a random walk at (x, y): the ground height there is taken as the ring search takes it (ground query at the NPC's z plus
	 * {@link NpcNavigator#GROUND_LIFT}), and the goal must be a node of the navigation graph. It must be called in the work queue of the NPC (the walk
	 * action of the AI calls it), because the navigator is shared with the movement steps.
	 *
	 * @return {x, y, z} of the goal, or null when navigation does not apply, no ground lies at (x, y) or the graph has no node at the goal
	 */
	public float[] navigationGoalOrNull(float x, float y) {
		// a flier's random walk keeps the straight geo path: its goal is not taken from the graph
		Graph graph = applicableNavigationGraph();
		if (graph == null || owner.isFlying()) {
			return null;
		}
		float[] goalPoint = navigatorFor(graph).groundAt(x, y, owner.getZ() + NpcNavigator.GROUND_LIFT);
		if (goalPoint == null) {
			if (isMoveLogging()) {
				AILogger.moveinfo(owner, "random goal probe: xy=" + x + "," + y + " groundZ=none");
			}
			return null;
		}
		if (graph.findNodeAtPosition(goalPoint) < 0) {
			if (isMoveLogging()) {
				AILogger.moveinfo(owner, "random goal probe: xy=" + x + "," + y + " groundZ=" + goalPoint[2] + " not on graph");
			}
			return null;
		}
		if (isMoveLogging()) {
			AILogger.moveinfo(owner, "random goal probe: xy=" + x + "," + y + " groundZ=" + goalPoint[2] + " ok npcZ=" + owner.getZ());
		}
		return goalPoint;
	}

	private Graph navigationGraph() {
		return GeoService.getInstance().getNavigationGraph(owner.getWorldId());
	}

	private NpcNavigator navigatorFor(Graph graph) {
		if (navigation == null || navigation.graph() != graph) {
			navigation = new NpcNavigator(this, owner, graph);
		}
		return navigation;
	}

	/**
	 * One order of native navigation, run when a step starts (see {@link #advanceStep}). The goal is {@code pointX/Y/Z}, which
	 * {@link NpcMoveGoal#prepare} has set for the destination (target object, point or forced point). The navigation instance is recreated when
	 * the NPC changes to a world with another graph.
	 *
	 * <p>For a creature target the NPC moves with {@link NpcNavigator#moveTowardTarget}, which follows the target walk and
	 * takes the goal from the target itself. The goal range is {@link NpcNavigator#range2ToTarget} of the two bound radii and the
	 * NPC's base attack range (stat in mm, divided by 1000). All other goals use the defaults.
	 */
	private void moveWithNavigation(Graph graph, float targetX, float targetY, float targetZ) {
		NpcNavigator navigator = navigatorFor(graph);
		boolean logMove = isMoveLogging();
		int code;
		if (goal.destination() == Destination.TARGET_OBJECT && owner.getChaseTarget() instanceof Creature target) {
			float selfRadius = PositionUtil.getBoundRadius(owner);
			float targetRadius = PositionUtil.getBoundRadius(target);
			boolean following = owner.getAi().getState() == AIState.FOLLOWING;
			// the range the AI counts as arrived within: the follow range while following, else the attack range
			float attackRange = following ? FollowEventHandler.FOLLOW_RANGE : owner.getGameStats().getAttackRange().getCurrent() / 1000f;
			float range2 = NpcNavigator.range2ToTarget(selfRadius, targetRadius, attackRange);
			boolean inStandingRange = (!following || logMove) && SimpleAttackManager.isTargetInStandingAttackRange(owner);
			boolean canSee = ((!following && inStandingRange) || logMove) && GeoService.getInstance().canSee(owner, target);
			if (!following && inStandingRange && !canSee) {
				// in range but behind an obstacle: the NPC cannot attack from here, so it keeps walking until nothing blocks the line
				range2 = 0f;
			}
			code = navigator.moveTowardTarget(target, range2);
			if (logMove) {
				AILogger.moveinfo(owner, "chase: centerDistance=" + PositionUtil.getDistance(owner, target) + " goalRange=" + Math.sqrt(range2)
						+ " attackRangeStat=" + attackRange + " selfRadius=" + selfRadius + " targetRadius=" + targetRadius + " inStandingAttackRange="
						+ inStandingRange + " canSee=" + canSee
						+ " dz=" + (target.getZ() - owner.getZ()) + " code=" + code);
			}
		} else {
			// the way home walks whole straight stages, one packet each; the other point walks take steps
			int flags = owner.getAi().isInState(AIState.RETURNING) || isWalkStage() ? NpcNavigator.FLAG_WHOLE_STAGE : 0;
			code = navigator.moveToward(new float[]{targetX, targetY, targetZ}, NpcNavigator.NO_IGNORE_ID,
					0f, flags);
		}
		// a failed search to the same goal is not repeated before one step has passed (see advanceStep)
		boolean failed = code == NpcNavigator.FAILED || code == NpcNavigator.NO_TRY_PATH_FIND;
		boolean targetDestination = goal.destination() == Destination.TARGET_OBJECT;
		boolean giveUpChase = failed && targetDestination && owner.getAi().getState() == AIState.FIGHT
				&& navigator.failingLongerThan(CHASE_FAIL_LIMIT_MS);
		if (failed && targetDestination && !giveUpChase) {
			retry.recordFailedGoal();
			retry.scheduleAtDeadline();
		} else {
			retry.clear(); // no reference to the target is kept longer than the wait needs it
		}
		if (logMove) {
			AILogger.moveinfo(owner, "navigation result: " + code);
		}
		if (!targetDestination) {
			// a point goal: the spawn point of a returning NPC, a random walk point, a forced walk point or a flee point
			boolean returning = owner.getAi().getState() == AIState.RETURNING;
			if (failed) {
				giveUpTracker.markPointUnreachable();
			} else if (code == NpcNavigator.ARRIVED) {
				if (returning && isAtReturnGoal()) {
					giveUpTracker.markArrivedHome();
				} else if (isReachedPoint()) {
					// a returning NPC stands on the ground point below or above a spawn point that has no node: the last bit is a teleport
					giveUpTracker.setPointUnreachable(returning);
				} else if (giveUpTracker.countPartialPathReachedLimit()) {
					giveUpTracker.markPointUnreachable();
				}
				// otherwise the path ended before the point (a partial path): the next step searches again from here
			}
		} else if (giveUpChase) {
			giveUpTracker.markChaseFailed(); // no way to the target for too long: the NPC gives the target up
		}
	}

	/**
	 * Ends the walk to a point that the navigation cannot reach, so the NPC does not stand in its AI state forever. A returning NPC is put on
	 * its spawn point and an NPC on a forced walk on its point, as a teleport to a waypoint it cannot reach. A random walk, a flight (fear, confuse)
	 * and any other state just end here. The AI is then told that the point is reached and goes on from there.
	 */
	private void giveUpPoint(long intent) {
		if (!isIntentCurrent(intent) || !owner.isSpawned() || owner.isDead()) {
			return;
		}
		AIState state = owner.getAi().getState();
		if (state == AIState.RETURNING) {
			NpcReturnTrip trip = owner.getAi() instanceof NpcAI npcAI ? npcAI.currentReturnTrip() : null;
			if (trip == null) {
				return;
			}
			RouteStep routeStep = route.isReturningToRoute() ? null : WalkManager.findReturnRouteStep(owner);
			teleportToReturnGoalIfCurrent(routeStep, trip, false);
			return;
		}
		float x = goal.pointX();
		float y = goal.pointY();
		float z = goal.pointZ();
		byte newHeading = owner.getHeading();
		boolean teleport = state == AIState.FORCED_WALKING;
		if (isMoveLogging()) {
			AILogger.moveinfo(owner, "point not reachable in state " + state + (teleport ? ": teleport to the point" : ": the walk ends here"));
		}
		abortMove();
		long stoppedIntent = intentNo; // the intent of the stop; a nested call of the stop may have begun another one
		if (stoppedIntent != intent + 1) {
			return;
		}
		if (teleport) {
			World.getInstance().updatePosition(owner, x, y, z, newHeading);
			if (!isIntentCurrent(stoppedIntent)) {
				return;
			}
			queuePositionSnapshotIfCurrent(stoppedIntent, true);
		}
		if (isIntentCurrent(stoppedIntent) && owner.getAi() instanceof NpcAI npcAI) {
			TargetEventHandler.onTargetReached(npcAI);
		}
	}


	/**
	 * Commits any return-goal fallback through one trip and one path, only while the trip is still the current one.
	 */
	public boolean teleportToReturnGoalIfCurrent(RouteStep routeStep, NpcReturnTrip trip, boolean requireElapsedDeadline) {
		if (!ownsWorkQueue()) {
			return callInWorkQueue(() -> teleportToReturnGoalIfCurrent(routeStep, trip, requireElapsedDeadline));
		}
		if (requireElapsedDeadline && trip == null) {
			return false;
		}
		if (!(owner.getAi() instanceof NpcAI npcAI)) {
			return false;
		}
		AbortMoveResult result;
		ReturnGoal goal;
		if (npcAI.currentReturnTrip() != trip || !npcAI.isInState(AIState.RETURNING) || !owner.isSpawned() || owner.isDead()
				|| (trip != null && (!npcAI.isCurrentReturnTrip(trip) || trip.isTimeoutClaimed()))) {
			return false;
		}
		if (trip != null && !npcAI.claimReturnFallback(trip, requireElapsedDeadline)) {
			return false;
		}
		if (trip != null && !npcAI.isCurrentReturnTrip(trip)) {
			return false;
		}
		goal = route.prepareReturnGoal(routeStep);
		result = abortMoveState(false, 0);
		route.restoreReturnGoal(goal);
		finishAbortMove(result);
		return finishReturnGoalTeleport(npcAI, goal, result.intent(), trip);
	}

	/**
	 * Stops only ordinary movement for the same still-active return trip; an elapsed fallback owns movement after its timeout claim.
	 */
	public boolean abortReturnMoveIfCurrent(NpcReturnTrip trip) {
		if (!ownsWorkQueue()) {
			return callInWorkQueue(() -> abortReturnMoveIfCurrent(trip));
		}
		if (!(owner.getAi() instanceof NpcAI npcAI)) {
			return false;
		}
		AbortMoveResult result;
		if (!npcAI.isCurrentReturnTrip(trip) || trip.isTimeoutClaimed()) {
			return false;
		}
		ReturnGoal goal = route.prepareReturnGoal(null);
		result = abortMoveState(false, 0);
		route.restoreReturnGoal(goal);
		finishAbortMove(result);
		return true;
	}

	private boolean finishReturnGoalTeleport(NpcAI npcAI, ReturnGoal goal, long intent, NpcReturnTrip trip) {
		if (!isCurrentReturn(npcAI, trip) || !isIntentCurrent(intent) || !owner.isSpawned() || owner.isDead()) {
			return false;
		}
		World.getInstance().updatePosition(owner, goal.x(), goal.y(), goal.z(), goal.heading());
		if (isIntentCurrent(intent)) {
			packets.sendReappearance();
		}
		if (isCurrentReturn(npcAI, trip) && isIntentCurrent(intent)) {
			TargetEventHandler.onTargetReached(npcAI);
		}
		return true;
	}

	private boolean isCurrentReturn(NpcAI npcAI, NpcReturnTrip trip) {
		return npcAI.currentReturnTrip() == trip && (trip == null ? npcAI.isInState(AIState.RETURNING) : npcAI.isCurrentReturnTrip(trip));
	}

	/**
	 * Movement mask of a step on the plain (non-navigation) path: the start mask with the turn bit when the step turns first, see
	 * {@link NpcNavigator#startMask}.
	 */
	byte stepMask(boolean turn) {
		return NpcNavigator.startMask(turn);
	}

	/**
	 * The stop packet carries the heading of the NPC. A fighting NPC that stops has reached its attack slot, which it walked to along the path, so it
	 * faces the target in the stop packet, not along its last step.
	 */
	@Override
	protected void setAndSendStopMove(Creature owner) {
		queueStopMove(owner);
	}

	@Override
	public boolean canStartMove() {
		return super.canStartMove() && owner.getAi().getState() != AIState.DESPAWNED;
	}

	@Override
	public void abortMove() {
		abortMove(false, 0);
	}

	/**
	 * Like {@link #abortMove}, but the stop packet is sent only if no new step begins within maxDelayMs. No stop is sent when the next
	 * order follows at once, as the way home after giving up a target does; a stop and a start within a few milliseconds would make the client move
	 * the NPC sideways and back.
	 */
	public void abortMoveDeferStop(long maxDelayMs) {
		abortMove(true, maxDelayMs);
	}

	private void abortMove(boolean deferStop, long maxDelayMs) {
		if (!ownsWorkQueue()) {
			runInWorkQueue(() -> abortMove(deferStop, maxDelayMs));
			return;
		}
		finishAbortMove(abortMoveState(deferStop, maxDelayMs));
	}

	/**
	 * Mutates step state, but leaves observer callbacks and packet delivery to the caller.
	 */
	private AbortMoveResult abortMoveState(boolean deferStop, long maxDelayMs) {
		boolean wasStarted;
		long intent;
		intent = beginIntent();
		retry.clear();
		wasStarted = isStarted();
		if (wasStarted) {
			packets.dropDeferredStop(); // the stop of this abort replaces an earlier deferred one
			resetMoveState();
			if (deferStop) {
				settleStanding();
				packets.deferStop(owner, maxDelayMs);
			} else {
				queueStopMove(owner);
			}
		}
		return new AbortMoveResult(wasStarted, intent);
	}

	private void finishAbortMove(AbortMoveResult result) {
		if (!result.wasStarted()) {
			return;
		}
		owner.getController().onStopMove();
	}

	/**
	 * Drops the stop of a give-up that still waits, so the NPC stands after giving up without a stop packet until its way home starts (see the not-at-home handler of the AI, which schedules the way home). The NPC already counts as not moving.
	 */
	public void cancelDeferredStop() {
		if (!ownsWorkQueue()) {
			runInWorkQueue(this::cancelDeferredStop);
			return;
		}
		packets.dropDeferredStop();
	}

	/**
	 * Forgets the target whose chase was given up without reaching it, and how often in a row. Called when the fight with the target is over (its
	 * give-up), and at death, despawn and spawn of the NPC. Within one fight the count is kept, so the NPC gives up after {@link NpcGiveUpTracker#MAX_ATTEMPTS_IN_A_ROW}.
	 */
	public void forgetUnreachableTarget() {
		if (!ownsWorkQueue()) {
			runInWorkQueue(this::forgetUnreachableTarget);
			return;
		}
		giveUpTracker.forgetUnreachableTarget();
	}

	/**
	 * Initialize values to default ones
	 */
	public void resetMove() {
		if (!ownsWorkQueue()) {
			runInWorkQueue(this::resetMove);
			return;
		}
		if (owner.getAi().isLogging()) {
			AILogger.moveinfo(owner, "MC perform stop");
		}
		beginIntent();
		resetMoveState();
		packets.forgetSentMovement(); // the reset sends no stop: the clients may still walk, so the next packet is sent whatever it tells
		owner.getController().onStopMove();
	}

	private void resetMoveState() {
		packets.flushDeferredStop();
		movementMask = MovementMask.IMMEDIATE;
		stepTracker.interruptStep();
		setStarted(false);
		pausedForRestriction = false;
		pausedForSkill = false;
		timers.cancel(NpcTimer.SKILL_RESUME);
		targetDestX = 0;
		targetDestY = 0;
		targetDestZ = 0;
		goal.resetPoint();
		retry.clear();
		giveUpTracker.resetForWalkReset();
		if (navigation != null) {
			navigation.reset();
		}
	}

	public WalkerTemplate getWalkerTemplate() {
		return route.getWalkerTemplate();
	}

	public void setWalkerTemplate(WalkerTemplate walkerTemplate, int stepIndex) {
		if (!ownsWorkQueue()) {
			runInWorkQueue(() -> setWalkerTemplate(walkerTemplate, stepIndex));
			return;
		}
		route.setWalkerTemplate(walkerTemplate, stepIndex);
	}

	public void setRouteStep(RouteStep step) {
		if (!ownsWorkQueue()) {
			runInWorkQueue(() -> setRouteStep(step));
			return;
		}
		route.setRouteStep(step);
	}

	public RouteStep getCurrentStep() {
		return route.getCurrentStep();
	}

	public boolean isReachedPoint() {
		return goal.isReachedPoint();
	}

	/**
	 * Whether the NPC stands on the point it walks to. An NPC that does not walk counts as arrived.
	 */
	public boolean isAtWalkPoint() {
		return !isStarted() || isReachedPoint();
	}

	public boolean isNextRouteStepChosen() {
		if (!ownsWorkQueue()) {
			return callInWorkQueue(this::isNextRouteStepChosen);
		}
		return route.isNextRouteStepChosen();
	}

	public boolean isChangingDirection() {
		return route.isChangingDirection();
	}

	@Override
	public final float getTargetX2() {
		return isStarted() ? targetDestX : owner.getX();
	}

	@Override
	public final float getTargetY2() {
		return isStarted() ? targetDestY : owner.getY();
	}

	@Override
	public final float getTargetZ2() {
		return isStarted() ? targetDestZ : owner.getZ();
	}

	public boolean isStop() {
		return route.isStop();
	}

	/**
	 * Walks a walker back to its route point. The route step becomes the current step, so the route goes on from there after the return.
	 */
	public boolean returnToRouteStep(RouteStep step) {
		if (!ownsWorkQueue()) {
			return callInWorkQueue(() -> returnToRouteStep(step));
		}
		route.setRouteStep(step);
		route.setReturningToRoute(true);
		boolean accepted = moveToNextPoint();
		if (!accepted) {
			route.setReturningToRoute(false);
		}
		return accepted;
	}

	public boolean isReturningToRoute() {
		return route.isReturningToRoute();
	}

	public void clearReturningToRoute() {
		if (!ownsWorkQueue()) {
			runInWorkQueue(this::clearReturningToRoute);
			return;
		}
		route.setReturningToRoute(false);
	}

	/**
	 * Whether a returning NPC stands at its goal: the route point of a walker, otherwise its spawn point.
	 */
	public boolean isAtReturnGoal() {
		return route.isAtReturnGoal();
	}

	public boolean returnToSpawn() {
		if (!ownsWorkQueue()) {
			return callInWorkQueue(this::returnToSpawn);
		}
		// the way home is one move to the spawn point, without back steps: on the navigation graph when it applies, else a straight stage
		SpawnTemplate spawn = owner.getSpawn();
		Graph graph = applicableNavigationGraph();
		// a flier keeps the spawn height: the ground height of homeZ is for walkers only
		float goalZ = graph != null && !owner.isFlying() ? route.homeZ(spawn, graph) : spawn.getZ();
		return moveToPoint(spawn.getX(), spawn.getY(), goalZ);
	}

	public boolean pollMoved() {
		return stepTracker.pollMoved();
	}

	public void resetMovementObserverPosition() {
		stepTracker.resetMovementObserverPosition();
	}

	/**
	 * Puts the NPC where a skill effect moved it (pull, stagger, stumble, knockback, air lift, simple move back). The position is written in the work queue of
	 * the NPC, so no step of the walk can write its own position over it.
	 * <p>
	 * This applies to every effect that moves an NPC. The client takes the new position from the skill result and gets no move packet for it: a running
	 * walk ends silently (see {@link #endWalkAfterEffect}), a stop that still waits is dropped, and the clients are remembered as standing at the new
	 * position. The walk resumes when the restriction ends, see {@link #onMovementRestrictionChanged}.
	 */
	public void moveByEffect(float x, float y, float z, byte heading, boolean updateKnownList) {
		if (!ownsWorkQueue()) {
			runInWorkQueue(() -> moveByEffect(x, y, z, heading, updateKnownList));
			return;
		}
		if (owner.isSpawned() && !owner.isDead()) {
			World.getInstance().updatePosition(owner, x, y, z, heading, updateKnownList);
			packets.dropDeferredStop(); // the stop of the old walk would carry the old position
			endWalkAfterEffect();
		}
	}

	/**
	 * Ends a running walk without a packet, because an effect moved the NPC. The walk keeps its destination and waits for the restriction of the effect.
	 * The clients stand where the effect put the NPC, so the packet filter remembers that state: a stop at that spot is left out until a new walk
	 * sends a packet of its own.
	 */
	void endWalkAfterEffect() {
		packets.rememberStandingAfterEffect();
		if (!isStarted()) {
			return;
		}
		long intent = intentNo;
		stepTracker.interruptStep();
		pausedForRestriction = true;
		settleStanding();
		updateLastMoveIfCurrent(intent);
		if (owner.getAi() instanceof NpcAI npcAI && npcAI.pendingGiveUp() != null) {
			npcAI.requestCombatAction(); // no step end follows now: the decision runs the pending give-up
		}
	}

	/**
	 * The NPC is at rest at home: the mask of the next position packet of a new observer is the immobile one.
	 */
	public void resetMovementMask() {
		movementMask = MovementMask.IMMEDIATE;
	}

	/**
	 * Forgets what the clients were told about the movement of this NPC, so the next movement packet is sent whatever it tells. Called after a change of the
	 * position that the clients get without a movement packet of this controller, such as a teleport, a forced move or an admin change of the position.
	 */
	public void forgetSentMovement() {
		if (!ownsWorkQueue()) {
			runInWorkQueue(this::forgetSentMovement);
			return;
		}
		packets.forgetSentMovement();
	}

	/**
	 * Sends the position of the NPC to the players who see it, the way a position snapshot does, and forgets what the clients were told before. Used by the
	 * effects that move an NPC and show its position with this packet.
	 */
	public void broadcastPositionSnapshot() {
		if (!ownsWorkQueue()) {
			runInWorkQueue(this::broadcastPositionSnapshot);
			return;
		}
		packets.sendPositionSnapshot(false);
	}
}
