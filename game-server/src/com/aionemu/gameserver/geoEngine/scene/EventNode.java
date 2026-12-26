package com.aionemu.gameserver.geoEngine.scene;

import com.aionemu.gameserver.geoEngine.collision.CollisionResults;
import com.aionemu.gameserver.services.event.EventService;

public final class EventNode extends DespawnableNode {

	private final int eventThemeId;

	public EventNode(int eventThemeId) {
		this.eventThemeId = eventThemeId;
	}

	@Override
	protected boolean canCollide(CollisionResults results) {
		return EventService.getInstance().getEventTheme().getId() == eventThemeId;
	}

	@Override
	public EventNode clone() throws CloneNotSupportedException {
		EventNode node = new EventNode(eventThemeId);
		node.copyFrom(this);
		return node;
	}
}
