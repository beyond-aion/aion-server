package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.templates.npc.TalkInfo;
import com.aionemu.gameserver.network.aion.AionClientPacket;

/**
 * @author alexa026, Avol, ATracer
 */
public class CM_SHOW_DIALOG extends AionClientPacket {

	private int targetObjectId;

	@Override
	protected void readImpl() {
		targetObjectId = readD();
	}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();
		if (player.isProtectionActive())
			player.getController().stopProtectionActiveTask();

		if (player.isTrading())
			return;

		if (player.getKnownList().getObject(targetObjectId) instanceof Npc target) {
			TalkInfo talkInfo = target.getObjectTemplate().getTalkInfo();
			if (talkInfo != null && !talkInfo.isCanTalkInvisible() && player.isInAnyHide())
				player.getEffectController().removeHideEffects();
			target.getController().onDialogRequest(player);
		}
	}
}
