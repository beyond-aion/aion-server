package com.aionemu.gameserver.geoEngine.scene;

import com.aionemu.gameserver.geoEngine.collision.Collidable;
import com.aionemu.gameserver.geoEngine.collision.CollisionResults;

public final class DoorNode extends ToggleableNode {

	private final int staticId;
	private final boolean openState;

	public DoorNode(int staticId, boolean openState) {
		this.staticId = staticId;
		this.openState = openState;
	}

	public int getStaticId() {
		return staticId;
	}

	public boolean isOpenState() {
		return openState;
	}

	@Override
	public int collideWith(Collidable other, CollisionResults results) {
		if (results.getIgnoreProperties() != null && staticId > 0 && results.getIgnoreProperties().getStaticId() == staticId)
			return 0;
		return super.collideWith(other, results);
	}

	@Override
	public DoorNode clone() throws CloneNotSupportedException {
		DoorNode node = new DoorNode(staticId, openState);
		node.instances.or(instances);
		node.copyFrom(this);
		return node;
	}
}
