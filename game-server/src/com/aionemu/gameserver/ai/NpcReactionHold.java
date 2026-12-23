package com.aionemu.gameserver.ai;

import java.util.ArrayList;
import java.util.List;

/**
 * Holds the reactions of one NPC while an effect is applied. The effect is applied first and the NPC reacts afterwards, so the NPC never reacts to a hit
 * at its old position. Only the reactions raised by the same thread are held; other threads are not affected.
 */
public final class NpcReactionHold {

	/** The reactions collected by the current thread, or null if the thread does not hold. */
	private final ThreadLocal<List<Runnable>> holding = new ThreadLocal<>();

	/**
	 * Runs the application and collects the reactions of this NPC raised by the same thread. The collected reactions run in order after the application,
	 * also when the application throws. A nested hold of the same thread only runs the application; the outermost hold releases the reactions.
	 *
	 * @param application the work that changes the NPC, e.g. an effect
	 */
	public void hold(Runnable application) {
		if (isHolding()) {
			application.run();
			return;
		}
		List<Runnable> reactions = new ArrayList<>();
		holding.set(reactions);
		try {
			application.run();
		} finally {
			holding.remove();
			runAll(reactions);
		}
	}

	/**
	 * Collects the reaction if the current thread holds. The reaction then runs when the hold ends, or at a {@link #flush()}.
	 *
	 * @return true if the reaction was collected, false if the thread does not hold and the caller must run the reaction
	 */
	public boolean defer(Runnable reaction) {
		List<Runnable> reactions = holding.get();
		if (reactions == null)
			return false;
		reactions.add(reaction);
		return true;
	}

	/**
	 * Runs the reactions collected so far by the current thread, in order. Reactions collected later stay until the hold ends. Does nothing if the thread
	 * does not hold.
	 */
	public void flush() {
		List<Runnable> reactions = holding.get();
		if (reactions == null || reactions.isEmpty())
			return;
		List<Runnable> pending = new ArrayList<>(reactions);
		reactions.clear();
		runAll(pending);
	}

	/** Whether the current thread holds the reactions of this NPC, so a reaction raised now waits for the end of the application. */
	public boolean isHolding() {
		return holding.get() != null;
	}

	private static void runAll(List<Runnable> reactions) {
		for (Runnable reaction : reactions)
			reaction.run();
	}
}
