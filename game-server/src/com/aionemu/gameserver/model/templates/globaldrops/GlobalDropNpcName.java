package com.aionemu.gameserver.model.templates.globaldrops;

import jakarta.xml.bind.Unmarshaller;
import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlType;

/**
 * @author Bobobear
 */

@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "GlobalDropNpcName")
public class GlobalDropNpcName {

	@XmlAttribute(name = "value", required = true)
	protected String name;

	@XmlAttribute(name = "function", required = true)
	protected StringFunction function;

	void afterUnmarshal(Unmarshaller u, Object parent) {
		name = name.toLowerCase();
	}

	public boolean matches(String npcName) {
		if (npcName == null)
			return false;
		String lower = npcName.toLowerCase();
		return switch (function) {
			case START_WITH -> lower.startsWith(name);
			case END_WITH -> lower.endsWith(name);
			case CONTAINS -> lower.contains(name);
			case EQUALS -> lower.equals(name);
		};
	}

	public String getValue() {
		return name;
	}

	public StringFunction getFunction() {
		return function;
	}
}
