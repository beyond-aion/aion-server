package com.aionemu.gameserver.model.templates.item;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlRootElement;

/**
 * @author ATracer
 */
@XmlAccessorType(XmlAccessType.NONE)
@XmlRootElement(name = "Godstone")
public class GodstoneInfo {

	@XmlAttribute
	private int skillid;
	@XmlAttribute
	private int skilllvl;
	@XmlAttribute
	private int probability;
	@XmlAttribute
	private int probabilityleft;
	@XmlAttribute
	private int breakprob;
	@XmlAttribute
	private int nonbreakcount;

	public int getSkillId() {
		return skillid;
	}

	public int getSkillLevel() {
		return skilllvl;
	}

	public int getProbability() {
		return probability;
	}

	public int getProbabilityLeft() {
		return probabilityleft;
	}

	public int getBreakProb() {
		return breakprob;
	}

	public int getNonBreakCount() {
		return nonbreakcount;
	}

}
