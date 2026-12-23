package com.aionemu.gameserver.skillengine.effect;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlType;

/**
 * @author ATracer
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "SubEffect")
public class SubEffect {

	@XmlAttribute(name = "skill_id", required = true)
	private int skillId;
	@XmlAttribute
	private int chance = 100;
	@XmlAttribute(name = "chance_delta")
	private int chanceDelta;
	@XmlAttribute(name = "addeffect")
	private boolean addEffect = false;

	public int getSkillId() {
		return skillId;
	}

	public int getChance(int skillLevel) {
		return chance + chanceDelta * skillLevel;
	}

	public boolean isAddEffect() {
		return addEffect;
	}

}
