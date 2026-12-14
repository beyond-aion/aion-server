package com.aionemu.gameserver.geoEngine.navigation.model;

public enum DespawnableType {

	NONE(0),
	EVENT(1),
	PLACEABLE(2),
	HOUSE(3),
	HOUSE_DOOR(4),
	TOWN_OBJECT(5),
	DOOR_STATE1(6),
	DOOR_STATE2(7),
	SHIELD(8);

	private final byte id;

	DespawnableType(int id) {
		this.id = (byte) id;
	}

	public byte getId() {
		return this.id;
	}

	public static DespawnableType getById(byte id) {
		for (DespawnableType type : values()) {
			if (id == type.id)
				return type;
		}
		throw new IllegalArgumentException("Invalid ID " + id);
	}
}
