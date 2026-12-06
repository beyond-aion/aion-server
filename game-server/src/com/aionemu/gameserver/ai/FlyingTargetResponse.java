package com.aionemu.gameserver.ai;

/**
 * What a fighting NPC does when its target is out of reach and the target flies.
 */
public enum FlyingTargetResponse {
	/** Chase the target like before: the NPC walks underneath it. */
	CHASE,
	/** Flee from the target for a while, see {@link FleeFromTarget}. */
	FLEE,
	/** Stand still and decide again later: the NPC cannot flee now. */
	WAIT
}
