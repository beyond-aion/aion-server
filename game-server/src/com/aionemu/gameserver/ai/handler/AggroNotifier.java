package com.aionemu.gameserver.ai.handler;

import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;

class AggroNotifier implements Runnable {

	private final boolean broadcast;
	private Npc aggressive;
	private Creature target;

	AggroNotifier(Npc aggressive, Creature target, boolean broadcast) {
		this.aggressive = aggressive;
		this.target = target;
		this.broadcast = broadcast;
	}

	@Override
	public void run() {
		aggressive.getAggroList().addHate(target, 1);
		if (broadcast)
			aggressive.getKnownList().forEachNpc(object -> object.getAi().onCreatureEvent(AIEventType.CREATURE_NEEDS_SUPPORT, aggressive));

		aggressive = null;
		target = null;
	}

}
