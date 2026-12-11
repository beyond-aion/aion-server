package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.skillengine.model.Skill;

/**
 * @author Cheatkiller
 */
public class CM_USE_CHARGE_SKILL extends AionClientPacket {

	@Override
	protected void readImpl() {
	}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();
		Skill chargeCastingSkill = player.getCastingSkill();
		if (chargeCastingSkill == null || !chargeCastingSkill.getSkillTemplate().isCharge())
			return;
		long chargeTimeMillis = System.currentTimeMillis() - chargeCastingSkill.getCastStartTime();
		player.getController().useChargeSkill(chargeCastingSkill, chargeTimeMillis);
	}
}
