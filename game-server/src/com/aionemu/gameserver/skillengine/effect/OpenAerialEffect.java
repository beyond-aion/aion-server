package com.aionemu.gameserver.skillengine.effect;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlType;

import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.stats.container.StatEnum;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.skillengine.model.SpellStatus;
import com.aionemu.gameserver.skillengine.model.SubEffectType;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * @author ATracer
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "OpenAerialEffect")
public class OpenAerialEffect extends EffectTemplate {

	@Override
	public AbnormalState getAbnormalState() {
		return AbnormalState.OPENAERIAL;
	}

	@Override
	public void applyEffect(Effect effect) {
		moveEffectedToTarget(effect, effect.getEffector());
		effect.addToEffectedController();
	}

	@Override
	public void calculate(Effect effect) {
		if (effect.getEffected().getEffectController().isAbnormalSetOrPending(AbnormalState.PULLED)
				|| effect.getEffected().getEffectController().isAbnormalSetOrPending(AbnormalState.STUMBLE)
				|| effect.getEffected().getEffectController().isAbnormalSetOrPending(AbnormalState.OPENAERIAL)
				|| effect.getEffected().getEffectController().isAbnormalSetOrPending(AbnormalState.STAGGER)
				|| effect.getEffected().getEffectController().isAbnormalSetOrPending(AbnormalState.SPIN)
				|| effect.getEffected().getEffectController().isForcedMoveLocked())
			return;

		if (!super.calculate(effect, StatEnum.OPENAERIAL_RESISTANCE, SpellStatus.OPENAERIAL))
			return;
		if (effect.isSubEffect() && !(effect.getEffected() instanceof Player))
			effect.setSubEffectType(SubEffectType.OPENAERIAL);
		float z = effect.getEffected().getZ();
		if (!effect.getEffected().isFlying()) {
			float geoZ = GeoService.getInstance().getZ(effect.getEffected().getWorldId(), effect.getEffected().getX(), effect.getEffected().getY(), effect.getEffected().getZ() + 2, effect.getEffected().getZ() - 1, effect.getEffected().getInstanceId());
			if (!Float.isNaN(geoZ)) {
				z = geoZ;
			}
		}
		effect.setTargetLoc(effect.getEffected().getX(), effect.getEffected().getY(), z);
	}

	@Override
	public void startEffect(Effect effect) {
		final Creature effected = effect.getEffected();
		effect.getEffected().getEffectController().removeParalyzeEffects();
		effect.setAbnormal(AbnormalState.OPENAERIAL);
		effected.getEffectController().setAbnormal(AbnormalState.OPENAERIAL);
		effected.getController().cancelCurrentSkill(effect.getEffector());
		if (effected instanceof Player player) {
			player.getFlyController().onStopGliding();
			player.getController().onStopMove();
		}
	}

	@Override
	public void endEffect(Effect effect) {
		effect.getEffected().getEffectController().unsetAbnormal(AbnormalState.OPENAERIAL);
	}
}
