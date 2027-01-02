package com.aionemu.gameserver.model.templates.walker;

import java.util.Collections;
import java.util.List;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlType;

@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "WalkerMap")
public class WalkerMap {

	@XmlAttribute(name = "map_id", required = true)
	private int mapId;

	@XmlElement(name = "route")
	private List<WalkerRoute> routes;

	public int getMapId() {
		return mapId;
	}

	public List<WalkerRoute> getRoutes() {
		return routes != null ? routes : Collections.emptyList();
	}
}
