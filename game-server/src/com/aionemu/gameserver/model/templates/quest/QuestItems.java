package com.aionemu.gameserver.model.templates.quest;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlType;

/**
 * @author MrPoke
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "QuestItems")
public class QuestItems {

	@XmlAttribute(name = "item_id")
	private int itemId;
	@XmlAttribute
	private long count = 1L;

	/**
	 * Constructor used by unmarshaller
	 */
	public QuestItems() {
		this.count = 1L;
	}

	public QuestItems(int itemId, long count) {
		this.itemId = itemId;
		this.count = count;
	}

	public int getItemId() {
		return itemId;
	}

	public long getCount() {
		return count;
	}

}
