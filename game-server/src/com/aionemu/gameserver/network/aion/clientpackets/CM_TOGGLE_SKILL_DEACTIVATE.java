package com.aionemu.gameserver.network.aion.clientpackets;

import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.skillengine.model.SkillTemplate;
import com.aionemu.gameserver.utils.audit.AuditLogger;

/**
 * @author ATracer
 */
public class CM_TOGGLE_SKILL_DEACTIVATE extends AionClientPacket {

	private int skillId;

	@Override
	protected void readImpl() {
		skillId = readUH();
		readH();
		readH();
	}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();
		SkillTemplate skillTemplate = DataManager.SKILL_DATA.getSkillTemplate(skillId);
		if (skillTemplate == null || (!skillTemplate.isToggle() && !skillTemplate.isStance())) {
			AuditLogger.log(player, "tried to remove non-toggle skill effect (" + skillId + ") through CM_TOGGLE_SKILL_DEACTIVATE");
			return;
		}
		player.getEffectController().removeEffect(skillId);

		if (player.getController().getStanceSkillId() == skillId)
			player.getController().stopStance();
	}
}
