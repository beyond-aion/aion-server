package com.aionemu.gameserver.ai.manager;

/**
 * What one run of the fight tick does, see {@link FightTick#nextAction}.
 */
public enum FightTickAction {
	/** The chase time has run out: the NPC gives its target up now. */
	GIVE_UP,
	/** The chase target is missing or no longer valid, or an immobile NPC waits out of reach: the combat decision runs again. */
	REQUEST_DECISION,
	/** Nothing to check: the normal decision flow handles attacking and chasing. */
	NOTHING
}
