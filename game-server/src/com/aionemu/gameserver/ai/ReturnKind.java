package com.aionemu.gameserver.ai;

/**
 * How a NPC goes home after a give-up. It is fixed when the return trip begins.
 */
public enum ReturnKind {
	/**
	 * The target cannot be attacked any more (hidden, dead, gone). The NPC walks home at walk speed without a deadline, and it accepts hate and damage on
	 * the way, so an attack starts the fight again.
	 */
	WALK_HOME,
	/**
	 * The give-up of a chase time, a distance or a path. The NPC runs home under the return deadline and ignores hate and damage on the way.
	 */
	RUN_HOME
}
