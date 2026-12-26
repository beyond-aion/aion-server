package com.aionemu.gameserver.model.templates.quest;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlType;

import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;

/**
 * @author antness
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "FinishedQuest", propOrder = { "questId", "reward", "branch" })
public class FinishedQuestCond {

	@XmlAttribute(name = "quest_id", required = true)
	protected int questId;
	@XmlAttribute(name = "reward")
	protected int reward = -1;
	@XmlAttribute
	protected int branch;

	boolean matches(QuestState qs) {
		if (qs == null || qs.getStatus() != QuestStatus.COMPLETE)
			return false;
		if (branch != 0 && qs.getBranch() != branch)
			return false;
		return reward < 0 || qs.getRewardGroup() != null && reward == qs.getRewardGroup();
	}

	public int getBranch() {
		return branch;
	}

	public int getQuestId() {
		return questId;
	}

	public int getReward() {
		return reward;
	}
}
