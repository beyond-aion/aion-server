package com.aionemu.gameserver.controllers.movement;

/** A creature near the search, for {@link CreatureAvoidance}, with its centre and body radius taken when the candidates were collected. */
record CreatureBody(float x, float y, float z, float radius) {
}
