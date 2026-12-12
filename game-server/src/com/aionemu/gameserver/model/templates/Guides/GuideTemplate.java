package com.aionemu.gameserver.model.templates.Guides;

import java.util.List;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlTransient;
import jakarta.xml.bind.annotation.XmlType;

import com.aionemu.gameserver.model.PlayerClass;
import com.aionemu.gameserver.model.Race;

/**
 * @author xTz
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "GuideTemplate")
public class GuideTemplate {

	@XmlAttribute(name = "level")
	private int level;
	@XmlAttribute(name = "classType")
	private PlayerClass classType;
	@XmlAttribute(name = "title")
	private String title;
	@XmlAttribute(name = "race")
	private Race race;
	@XmlElement(name = "reward_info")
	private String rewardInfo = "";
	@XmlElement(name = "message")
	private String message = "";
	@XmlElement(name = "select")
	private String select = "";
	@XmlElement(name = "survey")
	private List<SurveyTemplate> surveys;
	@XmlAttribute(name = "rewardCount")
	private int rewardCount;
	@XmlTransient
	private boolean isActivated = true;

	public int getLevel() {
		return this.level;
	}

	public PlayerClass getPlayerClass() {
		return this.classType;
	}

	public String getTitle() {
		return this.title;
	}

	public Race getRace() {
		return this.race;
	}

	public List<SurveyTemplate> getSurveys() {
		return this.surveys;
	}

	public String getMessage() {
		return this.message;
	}

	public String getSelect() {
		return this.select;
	}

	public String getRewardInfo() {
		return this.rewardInfo;
	}

	public int getRewardCount() {
		return this.rewardCount;
	}

	public boolean isActivated() {
		return isActivated;
	}

	public void setActivated(boolean isActivated) {
		this.isActivated = isActivated;
	}
}
