package com.aionemu.gameserver.controllers.movement;

/**
 * Creature avoidance of the NPC navigation: a node centre that a creature occupies costs 500 instead of the distance. This class holds the flag rule and the distance test. It has no world access:
 * {@link NpcNavigator} collects the creatures once per step and passes them in.
 */
final class CreatureAvoidance {

	/**
	 * The player flag, whether the NPC avoids players. Only the script interface sets it, so the constructor default
	 * 1 is used.
	 */
	static final boolean COLLIDABLE_WITH_PC = true;

	/** Extra clearance in metres added to the two radii. */
	static final float CLEARANCE = 0.5f;

	private CreatureAvoidance() {
	}

	/**
	 * Whether the NPC avoids players: the player flag, which is zero while the NPC is in combat run mode.
	 */
	static boolean avoidsPlayers(boolean combatRun, boolean collidableWithPc) {
		return !combatRun && collidableWithPc;
	}

	/**
	 * Whether a creature blocks the point: the 3D distance from the point to the creature centre is below the sum of the self radius,
	 * the creature radius and {@link #CLEARANCE}. The comparison is strict, so a distance equal to the sum does not block.
	 */
	static boolean isBlockedBy(float[] point, float selfRadius, CreatureBody[] bodies) {
		for (CreatureBody body : bodies) {
			float reach = selfRadius + body.radius() + CLEARANCE;
			float dx = point[0] - body.x();
			float dy = point[1] - body.y();
			float dz = point[2] - body.z();
			if (dx * dx + dy * dy + dz * dz < reach * reach) {
				return true;
			}
		}
		return false;
	}
}
