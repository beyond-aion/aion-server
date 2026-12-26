package com.aionemu.gameserver.questEngine.handlers.models;

import java.util.Set;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlType;

import com.aionemu.gameserver.questEngine.QuestEngine;
import com.aionemu.gameserver.questEngine.handlers.template.RewardChoice;

@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "RewardChoiceData")
public class RewardChoiceData extends XMLQuest {

	@XmlAttribute(name = "start_npc_id", required = true)
	private int startNpc;
	@XmlAttribute(name = "first_npc_id", required = true)
	private int firstNpc;
	@XmlAttribute(name = "second_npc_id", required = true)
	private int secondNpc;

	@Override
	public void register(QuestEngine questEngine) {
		questEngine.addQuestHandler(new RewardChoice(id, startNpc, firstNpc, secondNpc));
	}

	@Override
	public Set<Integer> getAlternativeNpcs(int npcId) {
		return null;
	}
}
