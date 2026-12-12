package com.aionemu.gameserver.model.templates.itemgroups;

import java.util.Collections;
import java.util.List;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlType;

/**
 * @author Rolandas
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "ManastoneGroup")
public class ManastoneGroup extends BonusItemGroup {

	@XmlElement(name = "item")
	private List<ItemRaceEntry> items;

	@Override
	public List<ItemRaceEntry> getItems() {
		return items == null ? Collections.emptyList() : items;
	}

}
