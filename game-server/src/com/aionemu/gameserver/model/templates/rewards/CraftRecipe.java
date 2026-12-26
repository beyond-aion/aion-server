package com.aionemu.gameserver.model.templates.rewards;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlType;

import com.aionemu.gameserver.model.templates.QuestTemplate;

/**
 * @author Rolandas
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "CraftRecipe")
public class CraftRecipe extends CraftReward {

	@XmlAttribute(name = "level", required = true)
	private int level;

	public int getLevel() {
		return level;
	}

	@Override
	protected boolean matchesQuest(QuestTemplate questTemplate) {
		if (!super.matchesQuest(questTemplate))
			return false;
		if (questTemplate.getCombineSkillPoint() < level)
			return false;
		if (questTemplate.getCombineSkillPoint() > getMaxLevel())
			return false;
		return true;
	}

	private int getMaxLevel() {
		return Math.min(level + 40, level / 100 * 100 + 99);
	}
}
