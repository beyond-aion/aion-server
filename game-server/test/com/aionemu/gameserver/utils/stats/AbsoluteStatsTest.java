package com.aionemu.gameserver.utils.stats;

import static org.junit.jupiter.api.Assertions.*;

import java.io.File;
import java.util.Set;

import jakarta.xml.bind.JAXB;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.dataholders.AbsoluteStatsData;
import com.aionemu.gameserver.model.stats.calc.AdditionStat;
import com.aionemu.gameserver.model.stats.calc.ReverseStat;
import com.aionemu.gameserver.model.stats.calc.StatCapUtil;
import com.aionemu.gameserver.model.stats.calc.functions.StatAbsFunction;
import com.aionemu.gameserver.model.stats.container.StatEnum;
import com.aionemu.gameserver.model.templates.item.ItemAttackType;
import com.aionemu.gameserver.model.templates.stats.ModifiersTemplate;
import com.aionemu.gameserver.skillengine.effect.AbsoluteStatToPCBuffEffect;
import com.aionemu.gameserver.skillengine.effect.AbsoluteStatToPCDebuffEffect;

class AbsoluteStatsTest {

	@Test
	void loadedSetIncludesItsAttackSchoolAsAnAbsoluteModifier() {
		AbsoluteStatsData sets = JAXB.unmarshal(new File("data/static_data/stats/absolute_stats.xml"), AbsoluteStatsData.class);
		var school = new AdditionStat(StatEnum.ATTACK_TYPE, ItemAttackType.PHYSICAL.ordinal(), null);
		for (var modifier : sets.getTemplate(24).getModifiers()) {
			if (modifier.getName() == StatEnum.ATTACK_TYPE)
				modifier.apply(school, Set.of());
		}
		assertTrue(school.isAbsolute());
		assertEquals(ItemAttackType.MAGICAL_WIND.ordinal(), school.getCurrent());
	}

	@Test
	void speedFlagComparesEachOverrideWithTheSameCappedSpeed() {
		var speed = new AdditionStat(StatEnum.SPEED, 6000, null);
		speed.addToBonus(9000);
		new StatAbsFunction(StatEnum.SPEED, 12000, false, false).apply(speed, Set.of());
		assertFalse(speed.differsFromCalculated());
		new StatAbsFunction(StatEnum.SPEED, 0, false, false).apply(speed, Set.of());
		assertTrue(speed.differsFromCalculated());
		new StatAbsFunction(StatEnum.SPEED, 12000, false, false).apply(speed, Set.of());
		assertFalse(speed.differsFromCalculated());
	}

	@Test
	void anAbsoluteCastingSpeedIsOnlyDisplayed() {
		var function = new StatAbsFunction(StatEnum.BOOST_CASTING_TIME, 1500, false, false);
		var castDuration = new ReverseStat(StatEnum.BOOST_CASTING_TIME, 3000, null);
		function.apply(castDuration, Set.of());
		assertFalse(castDuration.isAbsolute());
		assertEquals(3000, castDuration.getCurrent());
		var displayedSpeed = new ReverseStat(StatEnum.BOOST_CASTING_TIME, 1000, null);
		function.apply(displayedSpeed, Set.of(CalculationType.DISPLAY));
		assertTrue(displayedSpeed.isAbsolute());
		assertEquals(1500, displayedSpeed.getCurrent());
	}

	@Test
	void anAbsoluteBlockReductionIsThePercentageOfTheSet() {
		var reduction = new ReverseStat(StatEnum.DAMAGE_REDUCE, 100, null);
		new StatAbsFunction(StatEnum.DAMAGE_REDUCE, 30, false, false).apply(reduction, Set.of());
		assertTrue(reduction.isAbsolute());
		assertEquals(30, reduction.getCurrent());
	}

	@Test
	void zeroBaseMovementSpeedHasAZeroCap() {
		assertEquals(0, StatCapUtil.clampStatValue(StatEnum.SPEED, null, 0));
	}

	@Test
	void aBuffSetYieldsToAnyActiveSetAndADebuffSetOnlyToADebuffSet() {
		AbsoluteStatsData sets = JAXB.unmarshal(new File("data/static_data/stats/absolute_stats.xml"), AbsoluteStatsData.class);
		var buff = buffSet(sets.getTemplate(22));
		var debuff = debuffSet(sets.getTemplate(23));
		assertTrue(buff.yieldsGrantTo(buffSet(sets.getTemplate(22))));
		assertTrue(buff.yieldsGrantTo(debuffSet(sets.getTemplate(23))));
		assertFalse(debuff.yieldsGrantTo(buffSet(sets.getTemplate(22))));
		assertTrue(debuff.yieldsGrantTo(debuffSet(sets.getTemplate(23))));
		assertFalse(buff.yieldsGrantTo(buffSet(null)));
	}

	private static AbsoluteStatToPCBuffEffect buffSet(ModifiersTemplate set) {
		return new AbsoluteStatToPCBuffEffect() {
			@Override
			public ModifiersTemplate getModifiersSet() {
				return set;
			}
		};
	}

	private static AbsoluteStatToPCDebuffEffect debuffSet(ModifiersTemplate set) {
		return new AbsoluteStatToPCDebuffEffect() {
			@Override
			public ModifiersTemplate getModifiersSet() {
				return set;
			}
		};
	}
}
