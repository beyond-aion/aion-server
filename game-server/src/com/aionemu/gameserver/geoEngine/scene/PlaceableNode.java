package com.aionemu.gameserver.geoEngine.scene;

import com.aionemu.gameserver.geoEngine.collision.Collidable;
import com.aionemu.gameserver.geoEngine.collision.CollisionResults;

public final class PlaceableNode extends ToggleableNode {

	private final int staticId;

	public PlaceableNode(int staticId) {
		this.staticId = staticId;
	}

	public int getStaticId() {
		return staticId;
	}

	@Override
	public int collideWith(Collidable other, CollisionResults results) {
		if (results.getIgnoreProperties() != null && staticId > 0 && results.getIgnoreProperties().getStaticId() == staticId)
			return 0;
		return super.collideWith(other, results);
	}

	@Override
	public PlaceableNode clone() throws CloneNotSupportedException {
		PlaceableNode node = new PlaceableNode(staticId);
		node.instances.or(instances);
		node.copyFrom(this);
		return node;
	}
}
