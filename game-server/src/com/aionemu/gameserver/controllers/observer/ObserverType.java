package com.aionemu.gameserver.controllers.observer;

/**
 * @author ATracer
 */
public enum ObserverType {
	MOVE,
	ATTACK,
	/** damage was taken from a hit */
	ATTACKED,
	/** a hit arrived, whatever came of it: shields may have absorbed all damage, and auto attacks may have been dodged or resisted */
	HIT_RECEIVED,
	EQUIP,
	UNEQUIP,
	STARTSKILLCAST,
	DEATH,
	DOT_ATTACKED,
	ITEMUSE,
	ABNORMALSETTED,
	SUMMONRELEASE,
	SIT,
	HP_CHANGED,
	ENDSKILLCAST,
	BOOSTSKILLCOST
}
