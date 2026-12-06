package com.aionemu.gameserver.controllers;

import java.util.List;

import com.aionemu.gameserver.controllers.attack.AttackStatus;
import com.aionemu.gameserver.controllers.attack.ShieldDamage;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.skillengine.model.Effect;

final class DelayedOnAttack implements Runnable {

	private Creature target;
	private Creature creature;
	private int finalDamage;
	private AttackStatus attackStatus;
	private Effect criticalProcEffect;
	private final List<ShieldDamage> shieldDamages;
	private final boolean lethalHitLatched;

	DelayedOnAttack(Creature target, Creature creature, int finalDamage, AttackStatus attackStatus, Effect criticalProcEffect,
		List<ShieldDamage> shieldDamages, boolean lethalHitLatched) {
		this.target = target;
		this.creature = creature;
		this.finalDamage = finalDamage;
		this.attackStatus = attackStatus;
		this.criticalProcEffect = criticalProcEffect;
		this.shieldDamages = shieldDamages;
		this.lethalHitLatched = lethalHitLatched;
	}

	@Override
	public void run() {
		try {
			ShieldDamage.applyAll(shieldDamages, true); // reflected damage hits the attacker before the hit itself lands
			target.getController().onAttack(creature, finalDamage, attackStatus, criticalProcEffect);
		} finally {
			try {
				ShieldDamage.applyAll(shieldDamages, false); // protected damage
			} finally {
				if (lethalHitLatched)
					target.getLifeStats().releaseLethalHit();
				target = null;
				creature = null;
				criticalProcEffect = null;
			}
		}
	}

}
