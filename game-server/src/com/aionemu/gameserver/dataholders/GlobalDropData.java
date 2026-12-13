package com.aionemu.gameserver.dataholders;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.xml.bind.Unmarshaller;
import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlRootElement;
import jakarta.xml.bind.annotation.XmlTransient;

import com.aionemu.gameserver.model.templates.globaldrops.GlobalDropNpc;
import com.aionemu.gameserver.model.templates.globaldrops.GlobalRule;

/**
 * @author AionCool, Bobobear, Neon
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlRootElement(name = "global_rules")
public class GlobalDropData {

	@XmlElement(name = "gd_rule")
	private List<GlobalRule> globalDropRules;
	@XmlTransient
	private final List<GlobalRule> generalRules = new ArrayList<>();
	@XmlTransient
	private final Map<Integer, List<GlobalRule>> rulesByNpcId = new HashMap<>();

	void afterUnmarshal(Unmarshaller u, Object parent) {
		for (GlobalRule gr : globalDropRules) {
			if (gr.getGlobalRuleNpcs() != null) {
				for (GlobalDropNpc gdNpc : gr.getGlobalRuleNpcs().getGlobalDropNpcs())
					rulesByNpcId.computeIfAbsent(gdNpc.getNpcId(), _ -> new ArrayList<>()).add(gr);
			} else {
				generalRules.add(gr);
			}
		}
		globalDropRules = null;
	}

	public List<GlobalRule> getGeneralRules() {
		return generalRules;
	}

	public List<GlobalRule> getRulesForNpc(int npcId) {
		return rulesByNpcId.getOrDefault(npcId, Collections.emptyList());
	}

	public int size() {
		return generalRules.size() + (int) rulesByNpcId.values().stream().flatMap(List::stream).distinct().count();
	}
}
