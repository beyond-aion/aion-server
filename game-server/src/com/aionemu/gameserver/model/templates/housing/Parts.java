package com.aionemu.gameserver.model.templates.housing;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlType;

/**
 * @author Rolandas
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "Parts", propOrder = { "fence", "garden", "frame", "outwall", "roof", "infloor", "inwall", "door" })
public class Parts {

	protected Integer fence;
	protected Integer garden;
	protected Integer frame;
	protected Integer outwall;
	protected Integer roof;
	protected int infloor;
	protected int inwall;
	protected int door;

	public Integer getFence() {
		return fence;
	}

	public Integer getGarden() {
		return garden;
	}

	public Integer getFrame() {
		return frame;
	}

	public Integer getOutwall() {
		return outwall;
	}

	public Integer getRoof() {
		return roof;
	}

	public int getInfloor() {
		return infloor;
	}

	public int getInwall() {
		return inwall;
	}

	public int getDoor() {
		return door;
	}
}
