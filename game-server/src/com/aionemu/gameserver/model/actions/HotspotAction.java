package com.aionemu.gameserver.model.actions;

public enum HotspotAction {

	COOLDOWN(0),
	START(1),
	CANCEL(2),
	COMPLETE(3);

	private final int id;

	HotspotAction(int id) {
		this.id = id;
	}

	public int getId() {
		return id;
	}

	public static HotspotAction getById(int id) {
		for (HotspotAction action : values())
			if (action.id == id)
				return action;
		return null;
	}
}
