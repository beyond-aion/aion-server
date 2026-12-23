package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_RECIPE_LIST;

/**
 * @author SVDNESS
 */
public class CM_RECIPE_LIST extends AionClientPacket {

	@Override
	protected void readImpl() {}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();
		if (player == null) {
			return;
		}
		sendPacket(new SM_RECIPE_LIST(player.getRecipeList().getRecipes()));
	}
}
