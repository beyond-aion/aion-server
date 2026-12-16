package com.aionemu.gameserver.geoEngine.scene;

import java.util.BitSet;

import com.aionemu.gameserver.geoEngine.collision.Collidable;
import com.aionemu.gameserver.geoEngine.collision.CollisionResults;

public abstract class ToggleableNode extends DespawnableNode {

	protected final BitSet instances = new BitSet();

	public void setActive(int instanceId, boolean active) {
		synchronized (instances) {
			instances.set(instanceId, active);
		}
	}

	public boolean isActive(int instanceId) {
		synchronized (instances) {
			return instances.get(instanceId);
		}
	}

	@Override
	public int collideWith(Collidable other, CollisionResults results) {
		if (!isActive(results.getInstanceId()))
			return 0;
		return super.collideWith(other, results);
	}
}
