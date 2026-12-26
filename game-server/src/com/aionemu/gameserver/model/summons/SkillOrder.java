package com.aionemu.gameserver.model.summons;

import com.aionemu.gameserver.model.gameobjects.Creature;

/**
 * @author Rolandas, Neon
 */
public class SkillOrder {

	private final int skillId;
	private final int skillLvl;
	private final Creature target;
	private final boolean release;

	public SkillOrder(int skillId, int skillLvl, Creature target, boolean release) {
		this.skillId = skillId;
		this.skillLvl = skillLvl;
		this.target = target;
		this.release = release;
	}

	public int getSkillId() {
		return skillId;
	}

	public int getSkillLevel() {
		return skillLvl;
	}

	public Creature getTarget() {
		return target;
	}

	public boolean isRelease() {
		return release;
	}

}
