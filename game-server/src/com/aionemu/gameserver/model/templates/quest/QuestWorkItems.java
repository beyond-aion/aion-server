package com.aionemu.gameserver.model.templates.quest;

import java.util.Collections;
import java.util.List;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlType;

@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "QuestWorkItems", propOrder = { "questWorkItem" })
public class QuestWorkItems {

	@XmlElement(name = "quest_work_item")
	protected List<QuestItems> questWorkItem;

	public List<QuestItems> getQuestWorkItem() {
		return questWorkItem == null ? Collections.emptyList() : questWorkItem;
	}

}
