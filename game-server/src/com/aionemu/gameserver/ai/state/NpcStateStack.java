package com.aionemu.gameserver.ai.state;

import java.util.ArrayDeque;
import java.util.Deque;

import com.aionemu.gameserver.ai.NpcAI;

/**
 * The state stack of one NPC, like the state stack of the original server (push, pop, replace, pop if): only the top state
 * is active. The bottom state is never popped. Every change leaves the old top state and enters the new one. Not thread safe: the caller holds
 * the AI's lock.
 */
public final class NpcStateStack {

	private final Deque<NpcState> states = new ArrayDeque<>();

	public NpcStateStack(NpcState bottom) {
		states.push(bottom);
	}

	public NpcState top() {
		return states.peek();
	}

	public int size() {
		return states.size();
	}

	/** Puts a state on top. The state below is not left: it stays active underneath and continues when this one is popped. */
	public void push(NpcState state, NpcAI ai) {
		states.push(state);
		state.onEnter(ai);
	}

	/**
	 * Removes the top state. The state below is not entered again, it was never left. Does nothing when only the bottom state is left.
	 */
	public void pop(NpcAI ai) {
		if (states.size() < 2)
			return;
		states.pop().onExit(ai);
	}

	/** Removes the top only if it is the exact state instance captured by a callback. */
	public boolean popIf(NpcState expectedState, NpcAI ai) {
		if (top() != expectedState || states.size() < 2)
			return false;
		pop(ai);
		return true;
	}

	/** Replaces the top state. With only the bottom state on the stack, the bottom state is replaced. */
	public void replaceTop(NpcState state, NpcAI ai) {
		states.pop().onExit(ai);
		states.push(state);
		state.onEnter(ai);
	}
}
