package com.aionemu.gameserver.skillengine.effect;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlType;

import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.stats.container.StatEnum;
import com.aionemu.gameserver.network.aion.serverpackets.SM_POSITION;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.utils.PacketSendUtility;

/**
 * @author Yeats, SVDNESS
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "ConfuseEffect")
public class ConfuseEffect extends EffectTemplate {

	@Override
	public AbnormalState getAbnormalState() {
		return AbnormalState.CONFUSE;
	}

	@Override
	public void applyEffect(Effect effect) {
		Creature effected = effect.getEffected();
		effected.getEffectController().removeHideEffects();
		effect.addToEffectedController();
	}

	@Override
	public void calculate(Effect effect) {
		super.calculate(effect, StatEnum.CONFUSE_RESISTANCE, null);
	}

	@Override
	public void startEffect(Effect effect) {
		Creature effected = effect.getEffected();
		effect.setAbnormal(AbnormalState.CONFUSE);
		effected.getEffectController().setAbnormal(AbnormalState.CONFUSE);
		effected.getController().cancelCurrentSkill(effect.getEffector());
		if (effected instanceof Player) // npcs carry on with their fight, nothing but the cast they were busy with ends
			ForcedMovementTask.start(effect, position, new ConfuseTask(effected));
	}

	@Override
	public void endEffect(Effect effect) {
		Creature effected = effect.getEffected();
		effected.getEffectController().unsetAbnormal(AbnormalState.CONFUSE);
		if (effected instanceof Player player) {
			// a fear that is still on keeps its step, see ConfuseTask#isInControl
			if (!player.getEffectController().isUnderFear())
				player.getMoveController().abortMove();
			PacketSendUtility.broadcastPacketAndReceive(player, new SM_POSITION(player));
		}
	}
}
