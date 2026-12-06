package com.aionemu.gameserver.ai.handler;

import com.aionemu.gameserver.ai.NpcAI;

/**
 * @author ATracer
 */
public class MoveEventHandler {

	/**
	 * @param npcAI
	 */
	public static final void onMoveValidate(NpcAI npcAI) {
		if (npcAI.getOwner().canPerformMove()) {
			// like the original, every step checks sight at once, but at the current position, not at the step's end
			if (npcAI.getOwner().getMoveController().pollMoved())
				npcAI.getOwner().getController().onMove();
			TargetEventHandler.onTargetTooFar(npcAI);
		}
	}

	/**
	 * @param npcAI
	 */
	public static final void onMoveArrived(NpcAI npcAI) {
		npcAI.getOwner().getController().onMove();
		TargetEventHandler.onTargetReached(npcAI);
	}

}
