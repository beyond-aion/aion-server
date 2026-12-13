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
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * @author ATracer
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "StaggerEffect")
public class StaggerEffect extends EffectTemplate {

	@Override
	public AbnormalState getAbnormalState() {
		return AbnormalState.STAGGER;
	}

	@Override
	public void applyEffect(Effect effect) {
		moveEffectedToTarget(effect, effect.getEffector());
		effect.addToEffectedController();
	}

	@Override
	public void startEffect(Effect effect) {
		final Creature effected = effect.getEffected();
		effected.getEffectController().removeParalyzeEffects();
		effect.setAbnormal(AbnormalState.STAGGER);
		effected.getEffectController().setAbnormal(AbnormalState.STAGGER);
		effected.getController().cancelCurrentSkill(effect.getEffector());
		if (effected instanceof Player player) {
			player.getFlyController().onStopGliding();
			player.getController().onStopMove();
		}
	}

	@Override
	public void calculate(Effect effect) {
		if (effect.getEffected().getEffectController().isAbnormalSetOrPending(AbnormalState.PULLED)
				|| effect.getEffected().getEffectController().isAbnormalSetOrPending(AbnormalState.STAGGER)
				|| effect.getEffected().getEffectController().isAbnormalSetOrPending(AbnormalState.OPENAERIAL)
				|| effect.getEffected().getEffectController().isAbnormalSetOrPending(AbnormalState.STUMBLE)
				|| effect.getEffected().getEffectController().isForcedMoveLocked())
			return;

		if (!super.calculate(effect, StatEnum.STAGGER_RESISTANCE, SpellStatus.STAGGER))
			return;
		if (effect.isSubEffect() && !(effect.getEffected() instanceof Player))
			effect.setSubEffectType(SubEffectType.STAGGER);
		final Creature effector = effect.getEffector();
		final Creature effected = effect.getEffected();
		// Move effected 2 meters backward as on retail
		double radian = Math.toRadians(PositionUtil.convertHeadingToAngle(PositionUtil.getHeadingTowards(effector, effect.getEffected())));
		float x1 = (float) (Math.cos(radian) * 2);
		float y1 = (float) (Math.sin(radian) * 2);
		Vector3f closestCollision = GeoService.getInstance().getClosestCollision(effected, effected.getX() + x1, effected.getY() + y1, effected.getZ());
		effect.setTargetLoc(closestCollision.getX(), closestCollision.getY(), closestCollision.getZ());
	}

	@Override
	public void endEffect(Effect effect) {
		effect.getEffected().getEffectController().unsetAbnormal(AbnormalState.STAGGER);
	}
}
