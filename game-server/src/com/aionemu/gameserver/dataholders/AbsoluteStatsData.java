package com.aionemu.gameserver.dataholders;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.xml.bind.Unmarshaller;
import jakarta.xml.bind.annotation.*;

import com.aionemu.gameserver.model.stats.calc.functions.StatAbsFunction;
import com.aionemu.gameserver.model.stats.container.StatEnum;
import com.aionemu.gameserver.model.templates.stats.AbsoluteStatsTemplate;
import com.aionemu.gameserver.model.templates.stats.ModifiersTemplate;

/**
 * @author Rolandas
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "", propOrder = { "absoluteStats" })
@XmlRootElement(name = "absolute_stats")
public class AbsoluteStatsData {

	@XmlElement(name = "stats_set", required = true)
	protected List<AbsoluteStatsTemplate> absoluteStats;

	@XmlTransient
	private final Map<Integer, AbsoluteStatsTemplate> absoluteStatsData = new HashMap<>();

	void afterUnmarshal(Unmarshaller u, Object parent) {
		for (AbsoluteStatsTemplate stats : absoluteStats) {
			if (stats.getAttackType() != null)
				stats.getModifiers().getModifiers().add(new StatAbsFunction(StatEnum.ATTACK_TYPE, stats.getAttackType().ordinal(), false, false));
			absoluteStatsData.put(stats.getId(), stats);
		}
		absoluteStats = null;
	}

	public ModifiersTemplate getTemplate(int statSetId) {
		AbsoluteStatsTemplate stats = absoluteStatsData.get(statSetId);
		return stats == null ? null : stats.getModifiers();
	}

	public int size() {
		return absoluteStatsData.size();
	}

}
