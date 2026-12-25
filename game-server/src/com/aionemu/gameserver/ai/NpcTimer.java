package com.aionemu.gameserver.ai;

/**
 * The timer keys of one NPC. At most one timer is pending per key, see {@link NpcWorkQueue}.
 */
public enum NpcTimer {
	COMBAT_DECISION,
	TARGET_CHANGE,
	/** The one delayed walk action of an NPC (next route point, next random point, start of the way home). A new movement intent cancels it. */
	MOVE_ACTION,
	/** The renewed chase after the auto-attack animation. */
	CHASE_AFTER_ATTACK,
	/** The emergency reset of a skill use whose result deadline has passed. */
	SKILL_DEADLINE,
	/** The think of an NPC that lost its target, 750 ms after the loss. A newer loss replaces it; only cancelAll (death, despawn, respawn) cancels it. */
	THINK_AFTER_TARGET_LOSS,
	/** The return of the heading to the spawn heading while the NPC stands idle, 500 ms after the first idle think. */
	HEADING_RESET,
	/** The second send of the spawn heading, 500 ms after a NPC turned to it at its spawn point. The client may apply the heading of its last walk after the look-at packet. */
	HEADING_RESEND,
	/** The deadline of one return-home attempt. A newer attempt replaces it; a stale deadline does nothing. */
	RETURN_DEADLINE,
	/** The teleport to the return goal of a NPC that a movement-restricting effect hit on its way home, 500 ms after the effect. A second effect does not restart it. */
	RETURN_RESTRICTION_TELEPORT,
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
	/**
	 * The short pause after a movement or combat restriction ended (100 ms). Until it fires, neither the movement nor the combat decision runs; when it fires,
	 * both are re-evaluated. A restriction that starts meanwhile does not cancel it: the re-evaluation then finds the NPC still restricted.
	 */
	RESTRICTION_RECOVERY,
	/** The evaluation of the movement intent right after a walk starts or its goal changes, or after a movement restriction changed. */
	MOVE_EVALUATION,
	/** The periodic check of a flight from a flying target: the give-up rules and the end rules, and the flight's deadline. A new check replaces the old one. */
	FLEE_CHECK,
	/** The next flee point of a flight from a flying target, due at once after the previous step ended. */
	FLEE_STEP,
	/** The wake-up after a flight from a flying target: the NPC stands with its fight given up until its next wake-up, then walks on or goes home. */
	FLEE_PAUSE,
	/** The pause of a fighting NPC after it gave up a target that went out of sight: it decides again when the pause ends. A new give-up replaces it. */
	GIVE_UP_PAUSE,
	/** The pause after an NPC entered its fight, before its first combat action (100 ms). Until it fires, neither the combat decision nor the chase runs; when it fires, the decision is requested. */
	FIGHT_START_PAUSE,
	/** The repeating AI tick of a fighting NPC, see FightTick in the manager package. It runs only while the NPC is in FIGHT and plans its next run itself. Every leave of FIGHT cancels it. */
	FIGHT_TICK
}
