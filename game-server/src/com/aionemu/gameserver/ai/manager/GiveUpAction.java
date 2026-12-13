package com.aionemu.gameserver.ai.manager;

/**
 * What a chase-time give-up does at one check, see {@link GiveUpTiming#decide}.
 */
public enum GiveUpAction {
	/** The chase time has run out and no movement step, attack animation or skill cast runs: the target is given up now. */
	GIVE_UP_NOW,
	/** The chase time has run out, but an attack or skill animation or a cast still runs: the give-up waits for its end. */
	WAIT_FOR_ANIMATION,
	/** The chase time has run out, but a movement step still runs: the give-up waits for the end of the step. */
	WAIT_FOR_STEP,
	/** The chase time has not run out: there is nothing to give up. */
	NOTHING
}
