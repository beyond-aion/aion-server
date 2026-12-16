package com.aionemu.gameserver.controllers.observer;

import java.util.List;

import com.aionemu.gameserver.controllers.attack.AttackResult;
import com.aionemu.gameserver.controllers.attack.AttackStatus;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.skillengine.model.Effect;

/**
 * @author ATracer
 */
public class AttackCalcObserver {

	public boolean checkStatus(AttackStatus status) {
		return false;
	}

	public void checkShield(List<AttackResult> attackList, Effect effect, Creature attacker) {

	}

	public boolean checkAttackerStatus(AttackStatus status) {
		return false;
	}

	public AttackerCriticalStatus checkAttackerCriticalStatus(AttackStatus status, boolean isSkill) {
		return new AttackerCriticalStatus(false);
	}
}
