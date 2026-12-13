package com.aionemu.gameserver.skillengine.model;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlType;

/**
 * @author Rolandas
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "ChargedSkill")
public class ChargedSkill {

	@XmlAttribute(required = true)
	protected int id;

	@XmlAttribute(required = true)
	protected int time;

	public int getTime() {
		return time;
	}

	public int getId() {
		return id;
	}

}
