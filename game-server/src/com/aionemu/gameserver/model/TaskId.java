package com.aionemu.gameserver.model;

/**
 * @author ATracer
 */
public enum TaskId {
	DECAY,
	TELEPORT, // player teleport task after leave animation
	PRISON,
	PROTECTION_ACTIVE,
	DROWN,
	DESPAWN, // npc despawn task / player leaveWorld task after dc/sendlog error
	QUEST_FOLLOW, // Follow task checker
	PLAYER_UPDATE,
	INVENTORY_UPDATE,
	INSTANCE_KICK, // scheduled instance kick after team leave/kick
	GAG,
	ITEM_USE,
	ACTION_ITEM_NPC,
	HOUSE_OBJECT_USE,
	SKILL_USE,
	PET_UPDATE,
	SUMMON_FOLLOW,
	SURFACE_MATERIAL_ACTION,
	SHOUT,
	RANK_LIMIT_UNEQUIP, // grace period before items the abyss rank no longer allows are taken off
	RESURRECTION_TIMEOUT, // revive of a player who stays dead in the death window
	QUEST_ESCORT // periodic escort owner/range check on the following NPC
}
