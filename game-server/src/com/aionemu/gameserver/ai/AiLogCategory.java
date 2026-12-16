package com.aionemu.gameserver.ai;

/**
 * The kinds of AI debug output. A plain "//ai log" shows the standard kinds; the others are added on request, see the "ai" admin command.
 */
public enum AiLogCategory {

	/** State and substate changes of the NPC, with the cause. */
	STATE(true),
	/** Target handling: attacks received, hate, target changes and give-ups. */
	TARGET(true),
	/** Start and end of a skill use. */
	SKILL(true),
	/** Start of a flight from a target, its end and the walk home. */
	FLEE_RETURN(true),
	/** Attack timing and attack slots. One line per attack step, so it is loud. */
	ATTACK(false),
	/** Navigation results and failed path searches. */
	PATH(false),
	/** Movement start, stop and position packets. Very loud. */
	MOVE(false),
	/** Raw AI events, think steps and attack delay values. Very loud. */
	EVENT(false);

	private final boolean standard;

	AiLogCategory(boolean standard) {
		this.standard = standard;
	}

	/** Whether a plain "//ai log" shows this kind. */
	public boolean isStandard() {
		return standard;
	}
}
