package com.aionemu.gameserver.skillengine.effect;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlType;

import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.stats.container.StatEnum;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.skillengine.model.SpellStatus;

/**
 * @author ATracer
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "SpinEffect")
public class SpinEffect extends EffectTemplate {

	@Override
	public AbnormalState getAbnormalState() {
		return AbnormalState.SPIN;
	}

	@Override
	public void applyEffect(Effect effect) {
		effect.addToEffectedController();
	}

	@Override
	public void calculate(Effect effect) {
		if (effect.getEffected().getEffectController().isAbnormalSetOrPending(AbnormalState.PULLED)
			|| effect.getEffected().getEffectController().isAbnormalSetOrPending(AbnormalState.SPIN)
			|| effect.getEffected().getEffectController().isAbnormalSetOrPending(AbnormalState.OPENAERIAL)
			|| effect.getEffected().getEffectController().isAbnormalSetOrPending(AbnormalState.STAGGER)
			|| effect.getEffected().getEffectController().isAbnormalSetOrPending(AbnormalState.STUMBLE))
			return;
		super.calculate(effect, StatEnum.SPIN_RESISTANCE, SpellStatus.SPIN);
	}

	@Override
	public void startEffect(Effect effect) {
		final Creature effected = effect.getEffected();
		effect.getEffected().getEffectController().removeParalyzeEffects();
		effect.setAbnormal(AbnormalState.SPIN);
		effected.getEffectController().setAbnormal(AbnormalState.SPIN);
		effected.getController().cancelCurrentSkill(effect.getEffector());
		if (effected instanceof Player player) {
			player.getFlyController().onStopGliding();
			player.getMoveController().abortMove();
		}
	}

	@Override
	public void endEffect(Effect effect) {
		effect.getEffected().getEffectController().unsetAbnormal(AbnormalState.SPIN);
	}
}
