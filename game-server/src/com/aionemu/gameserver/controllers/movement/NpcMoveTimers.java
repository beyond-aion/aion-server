package com.aionemu.gameserver.controllers.movement;

import com.aionemu.gameserver.ai.NpcTimer;
import com.aionemu.gameserver.model.gameobjects.Npc;

final class NpcMoveTimers {

	private final Npc owner;

	NpcMoveTimers(Npc owner) {
		this.owner = owner;
	}

	/**
	 * Runs the task once after the delay (at least 0 ms) under the given key, replacing a pending timer of that key. The timer only waits; the task runs
	 * on the instant pool inside the NPC's work queue, so it is ordered with the AI events of that NPC. All step-end, region-boundary, path-retry,
	 * skill-resume and deferred-stop timers go through this method.
	 */
	void schedule(NpcTimer key, long delayMs, Runnable task) {
		owner.getWorkQueue().schedule(key, System.currentTimeMillis() + Math.max(0, delayMs), task);
	}

	void cancel(NpcTimer key) {
		owner.getWorkQueue().cancel(key);
	}

	boolean isPending(NpcTimer key) {
		return owner.getWorkQueue().isPending(key);
	}
}
