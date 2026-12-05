package com.aionemu.gameserver.skillengine.effect;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlType;

import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.stats.calc.functions.IStatFunction;
import com.aionemu.gameserver.model.stats.calc.functions.StatAbsFunction;
import com.aionemu.gameserver.model.stats.calc.functions.StatFunction;
import com.aionemu.gameserver.model.stats.container.StatEnum;
import com.aionemu.gameserver.model.templates.stats.ModifiersTemplate;
import com.aionemu.gameserver.skillengine.model.Effect;

/**
 * @author Rolandas
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "AbstractAbsoluteStatEffect")
public abstract class AbstractAbsoluteStatEffect extends BufEffect {

	@XmlAttribute(name = "statsetid")
	private int statSetId;

	/**
	 * @param effect
	 * @return
	 */
	@Override
	protected List<IStatFunction> getModifiers(Effect effect) {
		ModifiersTemplate modifiersSet = getModifiersSet();
		if (modifiersSet == null || !(effect.getEffected() instanceof Player))
			return List.of();
		List<IStatFunction> modifiers = new ArrayList<>(modifiersSet.getModifiers().size());
		for (StatFunction modifier : modifiersSet.getModifiers())
			modifiers.add(isDebuff() && modifier instanceof StatAbsFunction absoluteStat ? absoluteStat.asDebuff() : modifier);
		return modifiers;
	}

	/**
	 * @return True if this effect applies the debuff variant of an absolute stat set, whose values win over those of the buff variant.
	 */
	public boolean isDebuff() {
		return false;
	}

	@Override
	public boolean hasStatModifiers() {
		return true;
	}

	private boolean hasStatSet() {
		ModifiersTemplate modifiers = getModifiersSet();
		return modifiers != null && !modifiers.getModifiers().isEmpty();
	}

	@Override
	public void startEffect(Effect effect) {
		List<IStatFunction> modifiers = getModifiers(effect);
		startEffect(effect, modifiers);
		// a set restored on login has granted its values before logout
		if (!effect.isResumedFromSave() && !isAppliedOverActiveSet(effect))
			grantCurrentValues(effect.getEffected(), modifiers);
	}

	/**
	 * A set grants its current values only when it is applied to a player without an active set it yields to. A set replaced by this one has already
	 * ended at this point, so a recast grants the values again.
	 */
	private boolean isAppliedOverActiveSet(Effect effect) {
		return effect.getEffected().getEffectController().getAllEffects().stream()
			.filter(activeEffect -> activeEffect != effect)
			.flatMap(activeEffect -> activeEffect.getSuccessEffects().stream())
			.anyMatch(template -> template instanceof AbstractAbsoluteStatEffect activeSet && yieldsGrantTo(activeSet));
	}

	/**
	 * @return True if the active set keeps this one from granting current values. A debuff set wins over a buff set, so it only yields to another
	 *         debuff set, while a buff set yields to any.
	 */
	public boolean yieldsGrantTo(AbstractAbsoluteStatEffect activeSet) {
		return activeSet.hasStatSet() && (activeSet.isDebuff() || !isDebuff());
	}

	/**
	 * Absolute stats replace max HP, MP, DP and flight time instead of adding to them, so their bonus values are granted to the current ones once,
	 * when the set is applied.
	 */
	public static void grantCurrentValues(Creature effected, List<? extends IStatFunction> modifiers) {
		// absolute stat sets only exist on players, a summon or NPC gets the stat overrides but no current value grant
		if (!(effected instanceof Player player))
			return;
		Set<StatEnum> replacedStats = modifiers.stream()
			.filter(modifier -> modifier instanceof StatAbsFunction absoluteStat && !absoluteStat.isCurrentValueGrant())
			.map(IStatFunction::getName)
			.collect(Collectors.toSet());
		for (IStatFunction modifier : modifiers) {
			// a grant only comes with the maximum it belongs to
			if (modifier instanceof StatAbsFunction absoluteStat && absoluteStat.isCurrentValueGrant() && replacedStats.contains(modifier.getName())) {
				switch (modifier.getName()) {
					case MAXHP -> player.getLifeStats().grantHp(modifier.getValue());
					case MAXMP -> player.getLifeStats().increaseMp(modifier.getValue());
					case MAXDP -> player.getCommonData().addDp(modifier.getValue());
					case FLY_TIME -> player.getLifeStats().grantFp(modifier.getValue());
				}
			}
		}
	}

	/**
	 * @return the statSetId
	 */
	public ModifiersTemplate getModifiersSet() {
		return DataManager.ABSOLUTE_STATS_DATA.getTemplate(statSetId);
	}

}
