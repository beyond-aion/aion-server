package com.aionemu.gameserver.ai;

/**
 * The AI tick of an NPC. The base period of the AI tick is 2000 ms. Each NPC gets an offset of 0 to 200 ms derived from its object id, so NPCs do not
 * tick in step: the period is 2000 to 2200 ms and stays the same for the same NPC.
 */
public final class NpcTick {

	/** The base period of the AI tick in milliseconds. */
	private static final long BASE_PERIOD_MS = 2000;
	/** Number of offsets of the AI tick period: the offsets are the object id modulo this value, so 0 to 200 ms. */
	private static final int OFFSETS = 201;

	private NpcTick() {
	}

	/**
	 * The period of the AI tick of an NPC in milliseconds: the base period of 2000 ms plus the object id modulo 201, so 2000 to 2200 ms.
	 *
	 * @param objectId the object id of the NPC
	 */
	public static long periodMs(int objectId) {
		return BASE_PERIOD_MS + Math.floorMod(objectId, OFFSETS);
	}
}
