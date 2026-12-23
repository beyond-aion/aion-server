package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.model.DialogAction;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.services.DialogService;
import com.aionemu.gameserver.services.item.ItemRemodelService;
import com.aionemu.gameserver.utils.PositionUtil;

/**
 * @author Sarynth
 */
public class CM_ITEM_REMODEL extends AionClientPacket {

	private int npcObjId;
	private int targetItemObjId;
	private int sourceItemObjId;

	@Override
	protected void readImpl() {
		npcObjId = readD();
		targetItemObjId = readD();
		sourceItemObjId = readD();
		readD(); // skin transfer ticket, unused by 4.8 NPCs
	}

	@Override
	protected void runImpl() {
		Player activePlayer = getConnection().getActivePlayer();
		if (!(activePlayer.getKnownList().getObject(npcObjId) instanceof Npc npc) || npc.isDead() || activePlayer.isEnemy(npc))
			return;
		if (!DialogService.isInteractionAllowed(activePlayer, npc))
			return;
		if (!npc.getObjectTemplate().supportsAction(DialogAction.CHANGE_ITEM_SKIN) || !PositionUtil.isInTalkRange(activePlayer, npc)) {
			sendPacket(SM_SYSTEM_MESSAGE.STR_CHANGE_ITEM_SKIN_FAR_FROM_NPC());
			return;
		}
		ItemRemodelService.remodelItem(activePlayer, targetItemObjId, sourceItemObjId);
	}
}
