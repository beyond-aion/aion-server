package com.aionemu.gameserver.dataholders.loadingutils.adapters;

import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.xml.bind.annotation.adapters.XmlAdapter;

import com.aionemu.gameserver.controllers.attack.AttackStatus;

public class CounterSkillAdapter extends XmlAdapter<String, Set<AttackStatus>> {

	@Override
	public Set<AttackStatus> unmarshal(String value) {
		EnumSet<AttackStatus> statuses = EnumSet.noneOf(AttackStatus.class);
		for (String token : value.split(",")) {
			AttackStatus status = AttackStatus.valueOf(token.trim());
			if (!status.isCounterSkill())
				throw new IllegalArgumentException("Invalid counter skill status " + status);
			statuses.add(AttackStatus.getBaseStatus(status));
		}
		return Set.copyOf(statuses);
	}

	@Override
	public String marshal(Set<AttackStatus> statuses) {
		return statuses.isEmpty() ? null : statuses.stream().map(Enum::name).sorted().collect(Collectors.joining(","));
	}
}
