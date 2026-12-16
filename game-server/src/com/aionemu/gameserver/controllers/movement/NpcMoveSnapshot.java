package com.aionemu.gameserver.controllers.movement;

/**
 * The movement state that one packet told the clients of an NPC: the mask, the destination the packet carries (for a stop: the position where the NPC
 * stands) and the heading. {@link NpcMovementPackets} keeps the last one sent and leaves out packets that would tell the same again.
 */
record NpcMoveSnapshot(byte mask, float x, float y, float z, byte heading) {
}
