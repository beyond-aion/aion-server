package com.aionemu.gameserver.model.templates.globaldrops;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import jakarta.xml.bind.Unmarshaller;
import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlType;

/**
 * @author AionCool
 */

@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "GlobalDropNpcs")
public class GlobalDropNpcs {

	@XmlElement(name = "gd_npc")
	protected List<GlobalDropNpc> gdNpcs;

	void afterUnmarshal(Unmarshaller u, Object parent) {
		if (gdNpcs == null)
			return;
		Set<Integer> seen = new HashSet<>(gdNpcs.size());
		for (GlobalDropNpc gdNpc : gdNpcs) {
			if (!seen.add(gdNpc.getNpcId())) {
				String ruleInfo = parent instanceof GlobalRule rule ? " in rule \"" + rule.getRuleName() + "\"" : "";
				throw new IllegalArgumentException("Duplicate global drop NPC ID " + gdNpc.getNpcId() + ruleInfo);
			}
		}
	}

	public List<GlobalDropNpc> getGlobalDropNpcs() {
		if (gdNpcs == null) {
			gdNpcs = new ArrayList<>();
		}
		return this.gdNpcs;
	}
}
