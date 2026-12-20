package ai.quests;

import com.aionemu.gameserver.ai.AIName;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.questEngine.QuestEngine;
import com.aionemu.gameserver.skillengine.model.Effect;

import ai.AggressiveNpcAI;

@AIName("brigade_general_hellion")
public class BrigadeGeneralHellionAI extends AggressiveNpcAI {

	public BrigadeGeneralHellionAI(Npc owner) {
		super(owner);
	}

	@Override
	public void onEffectApplied(Effect effect) {
		super.onEffectApplied(effect);
		if (effect.getEffector() instanceof Player caster && !getOwner().isDead())
			QuestEngine.getInstance().onSpellApplied(getOwner(), caster);
	}
}
