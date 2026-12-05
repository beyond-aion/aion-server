package com.aionemu.gameserver.skillengine.model;

import jakarta.xml.bind.annotation.*;

@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "NpcTimes")
public class NpcTimes {

	@XmlAttribute(required = true)
	private String mesh;

	@XmlAttribute(required = true)
	private String weapon;

	@XmlList
	@XmlAttribute(name = "hit_times", required = true)
	private int[] hitTimes;

	@XmlAttribute
	private Integer length;

	public String getMesh() {
		return mesh;
	}

	public String getWeapon() {
		return weapon;
	}

	public int[] getHitTimes() {
		return hitTimes;
	}

	public Integer getLength() {
		return length;
	}
}
