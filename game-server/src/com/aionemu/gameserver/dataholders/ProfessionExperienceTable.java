package com.aionemu.gameserver.dataholders;

import java.util.List;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlRootElement;

/**
 * Skill experience that gathering and crafting skills need for each level.
 *
 * @author Birthright
 */
@XmlRootElement(name = "profession_experience_table")
@XmlAccessorType(XmlAccessType.NONE)
public class ProfessionExperienceTable {

	@XmlElement(name = "exp")
	private List<ProfessionExp> levels;

	/**
	 * @return experience a gathering skill must exceed to leave the given level, levels above the table need as much as its last one
	 */
	public int getGatheringExp(int skillLevel) {
		return getExp(skillLevel).gathering;
	}

	/**
	 * @return experience a crafting skill must exceed to leave the given level, levels above the table need as much as its last one
	 */
	public int getCraftingExp(int skillLevel) {
		return getExp(skillLevel).crafting;
	}

	public int getMaxLevel() {
		return levels.size();
	}

	private ProfessionExp getExp(int skillLevel) {
		return levels.get(Math.clamp(skillLevel, 1, getMaxLevel()) - 1);
	}

	@XmlAccessorType(XmlAccessType.NONE)
	private static class ProfessionExp {

		@XmlAttribute
		private int gathering;

		@XmlAttribute
		private int crafting;
	}
}
