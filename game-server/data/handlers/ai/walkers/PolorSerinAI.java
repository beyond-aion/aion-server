package ai.walkers;

import com.aionemu.gameserver.ai.AIName;
import com.aionemu.gameserver.ai.manager.EmoteManager;
import com.aionemu.gameserver.model.gameobjects.Npc;

import ai.GeneralNpcAI;

/**
 * @author Rolandas
 */
@AIName("polorserin")
public class PolorSerinAI extends GeneralNpcAI {

	public PolorSerinAI(Npc owner) {
		super(owner);
	}

	@Override
	protected void handleMoveArrived() {
		boolean adultsNear = getKnownList().stream()
			.anyMatch(obj -> obj.get() instanceof Npc npc && (npc.getNpcId() == 203129 || npc.getNpcId() == 203132) && isInRange(npc, getOwner().getAggroRange()));
		if (adultsNear)
			EmoteManager.emoteStartWalking(getOwner());
		else
			EmoteManager.emoteStartRunning(getOwner(), false);
		super.handleMoveArrived();
	}
}
