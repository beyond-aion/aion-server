package com.aionemu.gameserver.skillengine.condition;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlType;

import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.skillengine.model.FlyingRestriction;
import com.aionemu.gameserver.skillengine.model.Skill;

/**
 * @author Sippolo, kecimis
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "TargetFlyingCondition")
public class TargetFlyingCondition extends Condition {

	@XmlAttribute(required = true)
	protected FlyingRestriction restriction = FlyingRestriction.FLY;

	@Override
	public boolean validate(Skill env) {
		return isAllowedTarget(env.getFirstTarget());
	}

	@Override
	public boolean validate(Effect effect) {
		return isAllowedTarget(effect.getEffected());
	}

	public boolean isAllowedTarget(Creature target) {
		if (target == null)
			return false;
		return switch (restriction) {
			case ALL -> true;
			case FLY -> target.isFlying();
			case GROUND -> !target.isFlying();
		};
	}

}
