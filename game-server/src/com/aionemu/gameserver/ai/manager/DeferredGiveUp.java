package com.aionemu.gameserver.ai.manager;

import com.aionemu.gameserver.model.gameobjects.Creature;

/**
 * A give-up that waits for the end of the running action, kept by the NPC until it runs or is dropped (see {@link com.aionemu.gameserver.ai.NpcAI#deferGiveUp}).
 *
 * @param target the creature the give-up concerns: the hidden target, or the chase target when the chase time ran out; may be null for a chase time
 * @param reason why the give-up waits
 */
public record DeferredGiveUp(Creature target, GiveUpReason reason) {
}
