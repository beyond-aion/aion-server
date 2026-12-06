package com.aionemu.gameserver.ai;

/**
 * The timer keys of one NPC. At most one timer is pending per key, see {@link NpcWorkQueue}.
 */
public enum NpcTimer {
	COMBAT_DECISION,
	TARGET_CHANGE,
	/** The one delayed walk action of an NPC (next route point, next random point, start of the way home). A new movement intent cancels it. */
	MOVE_ACTION,
	/** The give-up timeout after the chase target was lost from sight. */
	TARGET_GIVEUP,
	/** The renewed chase after the auto-attack animation. */
	CHASE_AFTER_ATTACK,
	/** The emergency reset of a skill use whose result deadline has passed. */
	SKILL_DEADLINE,
	/** The think of an NPC that lost its target, 750 ms after the loss. A newer loss replaces it; only cancelAll (death, despawn, respawn) cancels it. */
	THINK_AFTER_TARGET_LOSS,
	/** The return of the heading to the spawn heading while the NPC stands idle, 500 ms after the first idle think. */
	HEADING_RESET,
	/** The deadline of one return-home attempt. A newer attempt replaces it; a stale deadline does nothing. */
	RETURN_DEADLINE,
	/** The end of the running movement step. The next step replaces it; dropping the step cancels it. */
	STEP_END,
	/** The moment the running step crosses into another world region, where the stored position is committed. */
	REGION_BOUNDARY,
	/** The next search for a goal whose path search failed or that the walk stood still at. */
	PATH_RETRY,
	/** The continuation of a walk that paused for a skill, at the end of the skill animation. */
	SKILL_RESUME,
	/** The stop packet of an aborted walk, sent only if no new step begins before it is due. */
	DEFERRED_STOP,
	/** The evaluation of the movement intent right after a walk starts or its goal changes, or after a movement restriction changed. */
	MOVE_EVALUATION,
	/** The periodic check of a flight from a flying target: the give-up rules and the end rules, and the flight's deadline. A new check replaces the old one. */
	FLEE_CHECK,
	/** The next flee point of a flight from a flying target, due at once after the previous step ended. */
	FLEE_STEP,
	/** The wake-up after a flight from a flying target: the NPC stands with its fight given up until its next wake-up, then walks on or goes home. */
	FLEE_PAUSE
}
