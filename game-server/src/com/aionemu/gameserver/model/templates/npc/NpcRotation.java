package com.aionemu.gameserver.model.templates.npc;

import jakarta.xml.bind.annotation.XmlEnum;
import jakarta.xml.bind.annotation.XmlType;

@XmlType(name = "NpcRotation")
@XmlEnum
public enum NpcRotation {
	ALWAYS,
	COMBAT_ONLY,
	NEVER
}
