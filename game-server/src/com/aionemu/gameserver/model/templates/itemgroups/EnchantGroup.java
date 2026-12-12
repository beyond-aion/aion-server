package com.aionemu.gameserver.model.templates.itemgroups;

import java.util.Collections;
import java.util.List;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlType;

import com.aionemu.gameserver.model.templates.rewards.IdLevelReward;

/**
 * @author Rolandas
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "EnchantGroup")
public class EnchantGroup extends BonusItemGroup {

	@XmlElement(name = "item")
	private List<IdLevelReward> items;

	@Override
	public List<IdLevelReward> getItems() {
		return items == null ? Collections.emptyList() : items;
	}

}
