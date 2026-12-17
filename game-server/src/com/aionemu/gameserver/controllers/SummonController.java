package com.aionemu.gameserver.controllers;

import com.aionemu.gameserver.controllers.attack.AttackRateBalance;
import com.aionemu.gameserver.controllers.attack.AttackStatus;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.animations.AttackAnimation;
import com.aionemu.gameserver.model.animations.AttackTypeAnimation;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Summon;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.summons.SkillOrder;
import com.aionemu.gameserver.model.summons.SummonMode;
import com.aionemu.gameserver.model.summons.UnsummonType;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ATTACK_STATUS.LOG;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ATTACK_STATUS.TYPE;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SUMMON_UPDATE;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.services.summons.SummonsService;
import com.aionemu.gameserver.skillengine.SkillEngine;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.skillengine.model.HopType;
import com.aionemu.gameserver.skillengine.model.Skill;
import com.aionemu.gameserver.taskmanager.tasks.PlayerMoveTaskManager;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.audit.MotionAudit;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * @author ATracer, RotO (Attack-speed hack protection), Sippolo
 */
public class SummonController extends CreatureController<Summon> {

	private static final int EARLIEST_HIT_TIME_DIVISOR = 8; // the earliest animation measured hits at a fifth of the attack interval, so an eighth leaves room

	private final AttackRateBalance rateBalance = new AttackRateBalance();

	@Override
	public void notKnow(VisibleObject object) {
		super.notKnow(object);
		if (getOwner().getMaster().equals(object))
			SummonsService.release(getOwner(), UnsummonType.DISTANCE);
	}

	/**
	 * Release summon
	 */
	public void release(final UnsummonType unsummonType) {
		SummonsService.release(getOwner(), unsummonType);
	}

	/**
	 * Called when a release was registered, before the summon despawns (which may happen delayed).
	 */
	public void onReleaseStart() {
	}

	/**
	 * Change to rest mode
	 */
	public void restMode() {
		SummonsService.restMode(getOwner());
	}

	public void setUnkMode() {
		SummonsService.setUnkMode(getOwner());
	}

	/**
	 * Change to guard mode
	 */
	public void guardMode() {
		SummonsService.guardMode(getOwner());
	}

	/**
	 * Change to attackMode
	 */
	public void attackMode(int targetObjId) {
		if (canAttack(targetObjId))
			SummonsService.attackMode(getOwner());
	}

	public boolean canAttack(int targetObjId) {
		return getOwner().getKnownList().getObject(targetObjId) instanceof Creature creature && getOwner().isEnemy(creature);
	}

	@Override
	public void attackTarget(Creature target, int time, AttackTypeAnimation clientTypeAnimation, AttackAnimation clientAnimation,
		boolean skipChecks) {
		if (target.isDeadOrDoomed()) {
			PacketSendUtility.sendPacket(getMaster(), SM_SYSTEM_MESSAGE.STR_INVALID_TARGET());
			return;
		}
		// the client keeps its summon attacking on its own, so an attack that isn't allowed right now is just dropped
		if (!getOwner().isEnemy(target))
			return;

		int attackSpeed = getOwner().getGameStats().getAttackSpeed().getCurrent();
		// the client announces the auto attack, so the same reach and sight the master needs has to hold here, and dropping is silent because the summon has no attack response
		if (!GeoService.getInstance().canSee(getOwner(), target))
			return;
		// summons without an attack range in their template (siege weapons, cannons) have no reach to check against
		if (getOwner().getObjectTemplate().getAttackRange() > 0) {
			float attackRange = 1 + getOwner().getGameStats().getAttackRange().getCurrent() / 1000f;
			if (!target.getAggroList().isHating(getOwner())) // the first auto attack can be announced while the summon is still closing in
				attackRange += PositionUtil.calculateMaxCoveredDistance(getOwner(), 100);
			if (!PositionUtil.isInAttackRange(getOwner(), target, attackRange))
				return;
		}

		// Stricter than retail: the retail server keeps a balance of 500 ms (reset every 60 s, capped at 700) that lateness fills and early attacks
		// drain, while AttackRateBalance starts at none and banks at most half an interval of lateness.
		long interval = rateBalance.takeInterval(System.currentTimeMillis());
		if (!rateBalance.tryAccept(interval, attackSpeed)) {
			MotionAudit.recordSummonAttack(getMaster(), interval, time, 0, false);
			MotionAudit.log(getMaster(), "attacked with " + getOwner().getName() + " after " + interval + " ms at " + attackSpeed + " ms attack speed, "
				+ rateBalance.getCheckedHeadStartMillis() + " ms ahead in total");
			return;
		}
		int hitTime = validateHitTime(time, attackSpeed);
		MotionAudit.recordSummonAttack(getMaster(), interval, time, hitTime, true);
		super.attackTarget(target, hitTime, clientTypeAnimation, clientAnimation, false);
	}

	/**
	 * Limits the hit time to what an attack animation can produce, as it schedules the damage and the client can send anything. Both the reported value
	 * and the attack interval scale with attack speed, so the value is a fixed fraction of the interval per summon, and none measured hits within an
	 * eighth of it or after a whole one.
	 */
	private int validateHitTime(int hitTime, int attackSpeed) {
		// Stricter than retail: the retail server only caps a summon's hit time at 10000 ms. If honest summons get corrected here, fall back to that cap.
		int earliestHitTime = attackSpeed / EARLIEST_HIT_TIME_DIVISOR;
		if (hitTime >= earliestHitTime && hitTime <= attackSpeed)
			return hitTime;
		MotionAudit.log(getMaster(), "sent hit time " + hitTime + " for an attack of " + getOwner().getName() + ", expected " + earliestHitTime + " to "
			+ attackSpeed + " (auto attacks every " + attackSpeed + " ms)");
		return Math.clamp(hitTime, earliestHitTime, attackSpeed);
	}

	@Override
	public void onAttack(Creature creature, Effect effect, TYPE type, int damage, boolean notifyAttack, LOG log, AttackStatus attackStatus,
		HopType hopType) {
		if (getOwner().isDead())
			return;

		if (getOwner().isReleaseUncancelable())
			return;

		super.onAttack(creature, effect, type, damage, notifyAttack, log, attackStatus, hopType);
		PacketSendUtility.sendPacket(getOwner().getMaster(), new SM_SUMMON_UPDATE(getOwner()));
	}

	@Override
	public void onTargetChanged(VisibleObject oldTarget, VisibleObject newTarget) {
		super.onTargetChanged(oldTarget, newTarget);
		getOwner().clearSkillOrders();
	}

	@Override
	public void onDespawn() {
		if (getOwner().getMode() == SummonMode.RELEASE)
			getOwner().getEffectController().removeAllEffects();
		super.onDespawn();
	}

	@Override
	public void onDie(Creature lastAttacker) {
		super.onDie(lastAttacker);
		SummonsService.release(getOwner(), UnsummonType.SUMMON_DEATH);
	}

	public void useSkill(SkillOrder order, int clientHitTime) {
		Creature creature = getOwner();
		if (!DataManager.PET_SKILL_DATA.petHasSkill(getOwner().getObjectTemplate().getTemplateId(), order.getSkillId())) {
			// hackers!)
			return;
		}
		Skill skill = SkillEngine.getInstance().getSkill(creature, order.getSkillId(), order.getSkillLevel(), order.getTarget());
		skill.setHate(order.getHate());
		skill.setClientHitTime(clientHitTime);
		if (skill.useSkill() && order.isRelease()) {
			SummonsService.release(getOwner(), UnsummonType.SKILL_ORDER);
		}
	}

	@Override
	public void onStartMove() {
		super.onStartMove();
		PlayerMoveTaskManager.getInstance().addPlayer(getOwner());
		updateZone();
	}

	@Override
	public void onStopMove() {
		super.onStopMove();
		PlayerMoveTaskManager.getInstance().removePlayer(getOwner());
	}

	protected Player getMaster() {
		return getOwner().getMaster();
	}
}
