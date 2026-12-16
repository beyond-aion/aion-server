package com.aionemu.gameserver.ai.manager;

/**
 * Why a give-up waits for the end of the running action, see {@link DeferredGiveUp}.
 */
public enum GiveUpReason {
	/**
	 * The chase target went out of sight (e.g. hide); its give-up runs at the end of the running step (see {@link AttackManager#runDeferredGiveUp}).
	 */
	LOST_TARGET,
	/**
	 * The chase time ran out while an action ran; the give-up waits for the end of the step, the animation or the cast.
	 */
	CHASE_TIME
}
