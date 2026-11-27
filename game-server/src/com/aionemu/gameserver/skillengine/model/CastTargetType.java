package com.aionemu.gameserver.skillengine.model;

/**
 * What a cast is aimed at, as sent with a skill use and its start and result packets.
 */
public enum CastTargetType {
	/** The selected target, sent as its object id */
	TARGET(0),
	/** A point on the ground, sent as x, y and z */
	POINT(1),
	/** A cannon shot, sent as eleven words: trajectory, impact point and one more */
	CANNON(2),
	/** A party member out of sight (like for summoning one), sent as its object id */
	PARTY_MEMBER_OUT_OF_SIGHT(3),
	/** Never valid, sent as an object id */
	INVALID(4);

	private final int id;

	CastTargetType(int id) {
		this.id = id;
	}

	public int getId() {
		return id;
	}

	/**
	 * @return the type with the given id, or null for an unknown one
	 */
	public static CastTargetType get(int id) {
		for (CastTargetType type : values())
			if (type.id == id)
				return type;
		return null;
	}
}
