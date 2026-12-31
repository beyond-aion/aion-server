package com.aionemu.gameserver.skillengine.effect;

import java.util.List;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlType;

import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.stats.calc.functions.IStatFunction;
import com.aionemu.gameserver.model.stats.calc.functions.StatCapFunction;
import com.aionemu.gameserver.model.stats.calc.functions.StatCapFunction.Bound;
import com.aionemu.gameserver.model.stats.container.StatEnum;
import com.aionemu.gameserver.skillengine.model.Effect;

/**
 * Keeps the attack delay of a player from dropping below the given percentage of its base plus the effect value.
 *
 * @author Dtem
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "AbsoluteSlowEffect")
public class AbsoluteSlowEffect extends BufEffect {

	@XmlAttribute
	private int percent;
	@XmlAttribute(name = "percent_delta")
	private int percentDelta;

	@Override
	protected List<IStatFunction> getModifiers(Effect effect) {
		if (!(effect.getEffected() instanceof Player))
			return List.of();
		int capPercent = percent + percentDelta * effect.getSkillLevel();
		return List.of(new StatCapFunction(StatEnum.ATTACK_SPEED, Bound.LOWER, calculateBaseValue(effect), capPercent));
	}

	@Override
	public boolean hasStatModifiers() {
		return true;
	}

}
