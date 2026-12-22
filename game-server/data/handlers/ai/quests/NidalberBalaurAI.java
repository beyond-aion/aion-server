package ai.quests;

import com.aionemu.gameserver.ai.AIName;
import com.aionemu.gameserver.model.EmotionType;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.model.templates.walker.RouteStep;
import com.aionemu.gameserver.network.aion.serverpackets.SM_EMOTION;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;

import ai.AggressiveNpcAI;

/**
 * Runs along its route to the ally who destroys the abyss gate and attacks them.
 * 
 * @author Yeats, Pad, Birthright
 */
@AIName("nidalber_balaur")
public class NidalberBalaurAI extends AggressiveNpcAI {

	private static final int KIMEIA = 204044, KARGATE = 204432;

	public NidalberBalaurAI(Npc owner) {
		super(owner);
	}

	@Override
	protected void handleMoveArrived() {
		super.handleMoveArrived();
		if (isAtRouteEnd())
			attackAlly();
	}

	@Override
	protected void handleNotAtHome() {
		if (isAtRouteEnd()) {
			attackAlly();
			return;
		}
		super.handleNotAtHome();
		if (getOwner().isPathWalker()) { // run instead of walking
			getOwner().setState(CreatureState.ACTIVE, true);
			PacketSendUtility.broadcastPacket(getOwner(), new SM_EMOTION(getOwner(), EmotionType.CHANGE_SPEED, 0, getObjectId()));
		}
	}

	private boolean isAtRouteEnd() {
		if (!getOwner().isPathWalker())
			return false;
		RouteStep step = getOwner().getMoveController().getCurrentStep();
		return step != null && step.isLastStep() && PositionUtil.isInRange(getOwner(), step.getX(), step.getY(), step.getZ(), 5);
	}

	private void attackAlly() {
		for (Npc ally : getPosition().getWorldMapInstance().getNpcs(KIMEIA, KARGATE)) {
			if (!ally.isDead() && !getAggroList().isHating(ally))
				getAggroList().addHate(ally, 100);
		}
	}
}
