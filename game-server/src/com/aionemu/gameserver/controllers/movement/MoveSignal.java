package com.aionemu.gameserver.controllers.movement;

/**
 * The one-shot signals of a walk. A signal raised while another one is still waiting is kept only if it has the higher ordinal.
 */
enum MoveSignal {
	NONE,
	ARRIVED_HOME,
	POINT_UNREACHABLE,
	CHASE_FAILED
}
