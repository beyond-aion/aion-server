package com.aionemu.gameserver.ai;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.utils.ThreadPoolManager;

/**
 * The work queue of one NPC: its ordered execution context. Events, timers and controller hooks of one NPC never run concurrently and run in arrival order,
 * like the original server, which receives all messages of one NPC through one connection and executes them one after another.
 * <ul>
 * <li>{@link #run} queues an action behind the current owner, or runs it at once when the work queue is free. It never blocks.</li>
 * <li>{@link #runNow} is for lifecycle events (spawn, despawn, death): it waits (bounded) until the work queue is free, so the event is fully executed before the caller continues.</li>
 * <li>Keyed timers ({@link #schedule(NpcTimer, long, Runnable)}): one pending timer per {@link NpcTimer} key; scheduling the same key replaces the pending timer. A timer fires
 * through the work queue (the timer thread only waits, the action runs on the instant pool inside the work queue), and a stale timer never runs.</li>
 * </ul>
 */
public final class NpcWorkQueue {

	private static final Logger log = LoggerFactory.getLogger(NpcWorkQueue.class);

	private static final int MAX_ACTIONS_PER_DRAIN = 32;
	private static final long MAX_NANOS_PER_DRAIN = 2_000_000L;
	private static final long RUN_NOW_MAX_WAIT_MS = 2000;
	/** Thread -> work queue it is currently waiting for in runNow; used to detect wait cycles between NPCs. */
	private static final Map<Thread, NpcWorkQueue> WAITING = new ConcurrentHashMap<>();

	private final Npc owner;
	private final Object lock = new Object();
	private final ArrayDeque<Runnable> queue = new ArrayDeque<>();
	private volatile Thread workQueueOwner;
	/** Number of runNow callers waiting for a busy work queue; guarded by lock. While it is above 0, run queues instead of taking a free work queue. */
	private int runNowWaiting;
	/**
	 * The threads that run a lifecycle action of this NPC unserialized after a failed wait; guarded by lock. See {@link #runUnserialized}. Several threads can
	 * run such actions at the same time, e.g. a death on one thread and a despawn on another while the owner is stuck.
	 */
	private final Set<Thread> unserializedRunners = new HashSet<>();
	private final ScheduledFuture<?>[] timerFutures = new ScheduledFuture<?>[NpcTimer.values().length];
	private final long[] timerSequence = new long[NpcTimer.values().length];
	private final long[] timerDueTime = new long[NpcTimer.values().length];

	public NpcWorkQueue(Npc owner) {
		this.owner = owner;
	}

	/**
	 * Schedules the action under the given key to run at the absolute time dueTime (epoch millis). A pending timer of the same key is cancelled and replaced.
	 * When it is due, the action runs in the work queue, but only if this is still the newest timer of its key.
	 */
	public void schedule(NpcTimer key, long dueTime, Runnable action) {
		synchronized (lock) {
			int ordinal = key.ordinal();
			if (timerFutures[ordinal] != null)
				timerFutures[ordinal].cancel(false);
			long sequence = ++timerSequence[ordinal];
			timerDueTime[ordinal] = dueTime;
			timerFutures[ordinal] = scheduleOnInstantPool(() -> run(() -> fire(key, sequence, action)), dueTime - System.currentTimeMillis());
		}
	}

	/** Runs inside the work queue when a timer is due: a stale timer (replaced or cancelled meanwhile) does nothing; otherwise the key is no longer pending. */
	private void fire(NpcTimer key, long sequence, Runnable action) {
		int ordinal = key.ordinal();
		synchronized (lock) {
			if (timerSequence[ordinal] != sequence)
				return;
			timerFutures[ordinal] = null;
			timerDueTime[ordinal] = 0;
		}
		action.run();
	}

	/** Cancels the pending timer of the given key; a timer that is already queued in the work queue becomes stale and does not run. */
	public void cancel(NpcTimer key) {
		synchronized (lock) {
			int ordinal = key.ordinal();
			++timerSequence[ordinal];
			if (timerFutures[ordinal] != null)
				timerFutures[ordinal].cancel(false);
			timerFutures[ordinal] = null;
			timerDueTime[ordinal] = 0;
		}
	}

	/**
	 * Cancels the pending AI action timers (MOVE_ACTION, CHASE_AFTER_ATTACK).
	 * All other keys, e.g. COMBAT_DECISION, TARGET_CHANGE, SKILL_DEADLINE and the delayed AI tasks, are not touched.
	 */
	public void cancelActionTimers() {
		cancel(NpcTimer.MOVE_ACTION);
		cancel(NpcTimer.CHASE_AFTER_ATTACK);
	}

	/** Cancels the timers of all keys; used when the life of the NPC ends (despawn, death). Queued work queue actions are not touched, they re-validate themselves. */
	public void cancelAll() {
		for (NpcTimer key : NpcTimer.values())
			cancel(key);
	}

	/** Returns whether a timer of the given key is pending. */
	public boolean isPending(NpcTimer key) {
		synchronized (lock) {
			return timerFutures[key.ordinal()] != null;
		}
	}

	/** Returns the due time (epoch millis) of the pending timer of the given key, or 0 if none is pending. */
	public long dueTime(NpcTimer key) {
		synchronized (lock) {
			return timerDueTime[key.ordinal()];
		}
	}

	/**
	 * Returns whether the calling thread owns the work queue, i.e. runs an action of this NPC right now (an AI event, a keyed timer, a movement task or a
	 * lifecycle action). Lock-free and exact for the calling thread, because only a thread itself takes and releases its ownership.
	 * A thread that runs a lifecycle action unserialized does not own the work queue: calls it makes through {@link #run} are queued behind the owner.
	 */
	public boolean isOwnedByCurrentThread() {
		return workQueueOwner == Thread.currentThread();
	}

	/**
	 * Runs the action in the work queue of this NPC. If the calling thread already owns the work queue, the action runs inline (re-entrant call). If another thread owns it,
	 * the action is queued and runs after the owner's actions, in arrival order; this call returns at once. If the work queue is free, the caller takes it and runs the
	 * action and whatever was queued meanwhile, bounded per drain; the rest continues on the thread pool. An exception of one action is logged and does not stop the work queue.
	 * While a {@link #runNow} caller waits for a busy work queue, a free work queue is not taken here: the action is queued and the waiting caller takes the work queue next.
	 */
	public void run(Runnable action) {
		Thread current = Thread.currentThread();
		boolean reentrant;
		boolean queuedBehind = false;
		synchronized (lock) {
			if (workQueueOwner != null && workQueueOwner != current) {
				queue.addLast(action);
				return;
			}
			if (workQueueOwner == null && runNowWaiting > 0) {
				// a runNow caller waits for the free work queue: it takes it next and runs the queue first
				queue.addLast(action);
				return;
			}
			reentrant = workQueueOwner == current;
			if (!reentrant) {
				workQueueOwner = current;
				if (!queue.isEmpty()) {
					// a bounded drain left work behind: keep the arrival order
					queue.addLast(action);
					queuedBehind = true;
				}
			}
		}
		if (reentrant) {
			execute(action);
			return;
		}
		drainAsOwner(queuedBehind ? null : action, current);
	}

	/**
	 * Runs the action in the work queue of this NPC after the delay (ms, 0 if negative). The timer thread only waits, the action runs on the instant pool inside the work queue.
	 * The caller can cancel the returned future. Unlike the keyed timers, this does not replace anything: a stale action (e.g. the cast or state it belongs to is gone)
	 * must check that itself.
	 */
	public ScheduledFuture<?> runLater(Runnable action, long delayMs) {
		return scheduleOnInstantPool(() -> run(action), delayMs);
	}

	/**
	 * Waits for the delay on the scheduled pool, then hands the action to the instant pool, so that many NPCs due at the same time do not queue behind the timer threads.
	 * Cancelling the returned future cancels the wait; a task already handed over is protected by the stale checks of its caller.
	 */
	private ScheduledFuture<?> scheduleOnInstantPool(Runnable action, long delayMs) {
		return ThreadPoolManager.getInstance().schedule(() -> ThreadPoolManager.getInstance().execute(action), Math.max(0, delayMs));
	}

	/**
	 * Runs a lifecycle action (spawn, despawn, death) in the work queue of this NPC and returns only after it has run. If another thread owns the work queue, waits until
	 * that owner has drained it, for at most 2 s; after that the action runs inline without taking ownership, so a cycle between two
	 * NPCs can never hang the server. World.removeObject holds no monitor of the NPC while it calls this, so a work queue action that removes its own NPC
	 * does not block the waiting caller. A wait that would close a cycle between NPCs is skipped as well.
	 * The actions queued when this call takes the work queue run first, in order; actions that arrive later follow the bounded drain.
	 * While this call waits, run queues new actions instead of taking the free work queue, so the wait is not starved; the queue then runs before the action.
	 * An interrupt does not end the wait early: the caller may carry the interrupt flag of a task that cancelled itself. The interrupt is remembered and the
	 * flag is set again when the wait is over. A runNow of this work queue inside an action that runs unserialized runs inline and does not wait a second time.
	 */
	public void runNow(Runnable action) {
		Thread current = Thread.currentThread();
		long deadline = System.currentTimeMillis() + RUN_NOW_MAX_WAIT_MS;
		boolean reentrant = false;
		boolean busy = false;
		boolean cycle = false;
		int queuedBefore = 0;
		synchronized (lock) {
			reentrant = workQueueOwner == current || unserializedRunners.contains(current);
			if (!reentrant) {
				// register before checking, so of two NPCs that start waiting at the same time at least one sees the other
				WAITING.put(current, this);
				if (wouldWaitInCycle(current)) {
					WAITING.remove(current);
					cycle = true;
				} else {
					runNowWaiting++;
					try {
						waitForFreeWorkQueue(deadline);
					} finally {
						WAITING.remove(current);
						runNowWaiting--;
					}
				}
				busy = workQueueOwner != null;
				if (!busy) {
					workQueueOwner = current;
					queuedBefore = queue.size();
				}
			}
		}
		if (reentrant) {
			execute(action);
			return;
		}
		if (busy) {
			if (cycle)
				log.debug("NPC {} work queue wait would form a cycle with another NPC, running the action unserialized", String.valueOf(owner));
			else
				log.warn("NPC {} work queue is still busy after {} ms, running the action unserialized", String.valueOf(owner), RUN_NOW_MAX_WAIT_MS);
			runUnserialized(action, current);
			return;
		}
		try {
			drainAllQueued(queuedBefore);
			execute(action);
			drain();
		} finally {
			releaseIfOwned(current);
		}
	}

	/**
	 * Waits until the work queue is free or the deadline has passed; the caller holds the lock. An interrupt is remembered and does not end the wait; the
	 * interrupt flag is set again before this returns.
	 */
	private void waitForFreeWorkQueue(long deadline) {
		boolean interrupted = false;
		try {
			long remaining = deadline - System.currentTimeMillis();
			while (workQueueOwner != null && remaining > 0) {
				try {
					lock.wait(remaining);
				} catch (InterruptedException e) {
					interrupted = true;
				}
				remaining = deadline - System.currentTimeMillis();
			}
		} finally {
			if (interrupted)
				Thread.currentThread().interrupt();
		}
	}

	/**
	 * Runs a lifecycle action without owning the work queue, after the wait for it failed. While it runs, a nested runNow of this work queue from the same thread
	 * (e.g. the AI event inside the despawn) runs inline instead of waiting again. Each such thread is marked on its own, so two of them can each run their nested
	 * runNow inline.
	 */
	private void runUnserialized(Runnable action, Thread current) {
		boolean marked;
		synchronized (lock) {
			marked = unserializedRunners.add(current);
		}
		try {
			execute(action);
		} finally {
			if (marked) {
				synchronized (lock) {
					unserializedRunners.remove(current);
				}
			}
		}
	}

	/**
	 * Returns whether waiting for the current owner would close a cycle: following the owners that each waiter in {@link #runNow} waits for leads back to the waiter.
	 * Reads the owners without their locks, so it is only a heuristic; a wrong answer means the bounded wait or an early unserialized run.
	 */
	private boolean wouldWaitInCycle(Thread waiter) {
		Thread t = workQueueOwner;
		for (int hops = 0; t != null && hops < 16; hops++) {
			if (t == waiter)
				return true;
			NpcWorkQueue next = WAITING.get(t);
			if (next == null)
				return false;
			t = next.workQueueOwner;
		}
		return false;
	}

	/** Runs the first action (if any) and drains the work queue; the caller already owns it. Ownership is released even if an Error escapes. */
	private void drainAsOwner(Runnable first, Thread current) {
		try {
			if (first != null)
				execute(first);
			drain();
		} finally {
			releaseIfOwned(current);
		}
	}

	/** Runs the first count queued actions in arrival order; the caller owns the work queue. Actions that arrive later are left to the bounded drain. */
	private void drainAllQueued(int count) {
		for (int i = 0; i < count; i++) {
			Runnable next;
			synchronized (lock) {
				next = queue.pollFirst();
			}
			if (next == null)
				return;
			execute(next);
		}
	}

	/** Runs queued actions while the caller owns the work queue, at most 32 actions or 2 ms per call. */
	private void drain() {
		long start = System.nanoTime();
		int executed = 0;
		while (true) {
			Runnable next;
			synchronized (lock) {
				next = queue.pollFirst();
				if (next == null) {
					workQueueOwner = null;
					lock.notifyAll();
					return;
				}
			}
			execute(next);
			++executed;
			if (executed >= MAX_ACTIONS_PER_DRAIN || System.nanoTime() - start >= MAX_NANOS_PER_DRAIN) {
				boolean more;
				synchronized (lock) {
					workQueueOwner = null;
					lock.notifyAll();
					more = !queue.isEmpty();
				}
				if (more)
					ThreadPoolManager.getInstance().execute(this::drainInPool);
				return;
			}
		}
	}

	/**
	 * Continues a drain that was bounded: takes the work queue only if it is still free, work is left and no runNow caller waits for it (that caller takes it and runs the queue).
	 */
	private void drainInPool() {
		Thread current = Thread.currentThread();
		synchronized (lock) {
			if (workQueueOwner != null || queue.isEmpty() || runNowWaiting > 0)
				return;
			workQueueOwner = current;
		}
		try {
			drain();
		} finally {
			releaseIfOwned(current);
		}
	}

	/**
	 * Releases the work queue if the given thread still owns it, and wakes the threads waiting in {@link #runNow}. If an Error left actions queued,
	 * hands them over to the pool, so they do not wait for the next call.
	 */
	private void releaseIfOwned(Thread current) {
		boolean more = false;
		synchronized (lock) {
			if (workQueueOwner != current)
				return;
			workQueueOwner = null;
			lock.notifyAll();
			more = !queue.isEmpty();
		}
		if (more)
			ThreadPoolManager.getInstance().execute(this::drainInPool);
	}

	/** Runs one action of the work queue; an exception is logged, an Error is not caught. */
	private void execute(Runnable action) {
		try {
			action.run();
		} catch (Exception e) {
			log.error("Exception in the action of NPC {}", String.valueOf(owner), e);
		}
	}
}
