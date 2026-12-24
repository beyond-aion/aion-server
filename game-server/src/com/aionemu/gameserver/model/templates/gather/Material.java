package com.aionemu.gameserver.model.templates.gather;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlType;

import com.aionemu.gameserver.model.templates.L10n;

/**
 * @author ATracer
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "Material")
public class Material implements Comparable<Material>, L10n {

	@XmlAttribute
	protected String name;
	@XmlAttribute
	protected int itemid;
	@XmlAttribute
	protected int nameid;
	@XmlAttribute
	protected int rate;
	@XmlAttribute
	protected int maxSuccess;
	@XmlAttribute
	protected int maxFailure;

	public String getName() {
		return name;
	}

	public int getItemId() {
		return itemid;
	}

	@Override
	public int getL10nId() {
		return nameid;
	}

	public int getRate() {
		return rate;
	}

	/**
	 * @return The size of the success bar, materials without bars are gathered in a single step
	 */
	public int getMaxSuccess() {
		return maxSuccess;
	}

	public int getMaxFailure() {
		return maxFailure;
	}

	@Override
	public int compareTo(Material o) {
		return o.rate - rate;
	}

}
