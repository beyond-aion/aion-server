package com.aionemu.gameserver.skillengine.effect;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlType;

import com.aionemu.gameserver.geoEngine.math.Vector3f;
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
		Creature effected = effect.getEffected();
		Vector3f pos = effected instanceof Player player ? GeoService.getInstance().calculateCurrentGeoPosition(player)
			: new Vector3f(effected.getX(), effected.getY(), effected.getZ());
		float z = pos.getZ();
		if (!effected.isFlying()) {
			float geoZ = GeoService.getInstance().getZ(effected.getWorldId(), pos.getX(), pos.getY(), z + 2, z - 1, effected.getInstanceId());
			if (!Float.isNaN(geoZ))
				z = geoZ;
		}
		effect.setTargetLoc(pos.getX(), pos.getY(), z);
	}

	@Override
	public void startEffect(Effect effect) {
		final Creature effected = effect.getEffected();
		effect.getEffected().getEffectController().removeParalyzeEffects();
		effect.setAbnormal(AbnormalState.OPENAERIAL);
		effected.getEffectController().setAbnormal(AbnormalState.OPENAERIAL);
		effected.getController().cancelCurrentSkill(effect.getEffector());
		if (effected instanceof Player player) {
			player.getController().onStopMove();
		}
	}

	@Override
	public void endEffect(Effect effect) {
		effect.getEffected().getEffectController().unsetAbnormal(AbnormalState.OPENAERIAL);
	}
}
