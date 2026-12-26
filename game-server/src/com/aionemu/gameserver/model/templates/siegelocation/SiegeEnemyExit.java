package com.aionemu.gameserver.model.templates.siegelocation;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlType;

import com.aionemu.gameserver.model.Race;

/**
 * A position outside a siege location, where enemies inside of it are sent to before the siege starts.
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "SiegeEnemyExit")
public class SiegeEnemyExit {

	@XmlAttribute(required = true)
	private float x;
	@XmlAttribute(required = true)
	private float y;
	@XmlAttribute(required = true)
	private float z;
	@XmlAttribute(required = true)
	private byte h;
	@XmlAttribute
	private Race race;

	public float getX() {
		return x;
	}

	public float getY() {
		return y;
	}

	public float getZ() {
		return z;
	}

	public byte getHeading() {
		return h;
	}

	public boolean isFor(Race race) {
		return this.race == null || this.race == race;
	}
}
