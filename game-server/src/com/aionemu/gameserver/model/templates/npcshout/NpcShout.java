package com.aionemu.gameserver.model.templates.npcshout;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlType;

import com.aionemu.gameserver.model.gameobjects.Npc;

/**
 * @author Rolandas
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "NpcShout")
public class NpcShout {

	@XmlAttribute(name = "string_id", required = true)
	protected int stringId;

	@XmlAttribute(name = "when", required = true)
	protected ShoutEventType when;

	@XmlAttribute(name = "pattern")
	protected String pattern;

	@XmlAttribute(name = "param")
	protected String param;

	@XmlAttribute(name = "skill_no")
	protected Integer skillNo;

	@XmlAttribute(name = "poll_delay")
	protected Integer pollDelay;

	public int getStringId() {
		return stringId;
	}

	public ShoutEventType getWhen() {
		return when;
	}

	public String getPattern() {
		return pattern;
	}

	public String getParam() {
		return param;
	}

	public int getSkillNo() {
		if (skillNo == null)
			return 0;
		return skillNo;
	}

	public int getPollDelay() {
		if (pollDelay == null)
			return 0;
		return pollDelay;
	}

	public int getShoutRange(Npc npc) {
		return npc.getObjectTemplate().getMinimumShoutRange();
	}

}
