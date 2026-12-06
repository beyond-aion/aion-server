package com.aionemu.gameserver.skillengine.effect;

import java.util.List;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlType;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.stats.calc.functions.IStatFunction;
import com.aionemu.gameserver.model.stats.calc.functions.StatCapFunction;
import com.aionemu.gameserver.model.stats.calc.functions.StatCapFunction.Bound;
import com.aionemu.gameserver.model.stats.container.StatEnum;
import com.aionemu.gameserver.skillengine.model.Effect;

/**
 * Caps the movement speed of a player at the effect value.
 *
 * @author Dtem
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "AbsoluteSnareEffect")
public class AbsoluteSnareEffect extends BufEffect {

	@Override
	protected List<IStatFunction> getModifiers(Effect effect) {
		if (!(effect.getEffected() instanceof Player))
			return List.of();
		int speed = calculateBaseValue(effect);
		return List.of(new StatCapFunction(StatEnum.SPEED, Bound.UPPER, speed), new StatCapFunction(StatEnum.FLY_SPEED, Bound.UPPER, speed));
	}

	@Override
	public boolean hasStatModifiers() {
		return true;
	}

}
