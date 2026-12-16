package com.aionemu.gameserver.controllers.movement;

import java.util.function.IntPredicate;

import com.aionemu.gameserver.geoEngine.navigation.search.EdgeObstacles;

/**
 * Edge obstacles of the target walk check of {@link NpcNavigator#predictedGoal}: the blocked nodes, and no creature. The target's walk does not
 * stop at the creatures that the NPC avoids.
 */
final class BlockedNodesOnly implements EdgeObstacles {

	private final IntPredicate blockedNodes;

	BlockedNodesOnly(IntPredicate blockedNodes) {
		this.blockedNodes = blockedNodes;
	}

	@Override
	public boolean blocked(int node) {
		return blockedNodes.test(node);
	}

	@Override
	public boolean creatureAt(float[] point) {
		return false;
	}
}
