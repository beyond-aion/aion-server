package com.aionemu.gameserver.skillengine.effect;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlType;

/**
 * @author Rolandas
 */
@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "AbsoluteStatToPCDebuff")
public class AbsoluteStatToPCDebuffEffect extends AbstractAbsoluteStatEffect {

	@Override
	public boolean isDebuff() {
		return true;
	}

}
