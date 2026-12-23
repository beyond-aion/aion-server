package com.aionemu.gameserver.model.stats.container;

import java.util.Set;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.model.skill.NpcSkillEntry;
import com.aionemu.gameserver.model.stats.calc.Stat2;
import com.aionemu.gameserver.model.templates.npc.AbyssNpcType;
import com.aionemu.gameserver.model.templates.stats.StatsTemplate;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.stats.CalculationType;

/**
 * @author xavier, Estrayl
 */
public class NpcGameStats extends CreatureGameStats<Npc> {

	private long lastAttackTime = 0;
	private long lastAttackedTime = 0;
	private long lastHateTime = 0;
	private long lastSkillTime = 0;
	private int nextSkillDelay = 0;
	private NpcSkillEntry lastSkill = null;
	private volatile long animationEnd;
	private volatile long autoAttackAnimationEnd;
	private long fightStartingTime = 0;
	private long nextGeoZUpdate;
	private long lastChangeTarget = 0;

	public NpcGameStats(Npc owner) {
		super(owner);
	}

	@Override
	protected void onStatsChange(Effect effect) {
		super.onStatsChange(effect);
		checkSpeedStats();
	}

	/**
	 * Sends the speed when it changed. A running long step of the NPC is then recomputed at the new speed, see
	 * {@code NpcMoveController#onSpeedChanged}.
	 */
	@Override
	protected boolean checkSpeedStats() {
		boolean changed = super.checkSpeedStats();
		if (changed) {
			owner.getMoveController().onSpeedChanged();
		}
		return changed;
	}

	@Override
	public StatsTemplate getStatsTemplate() {
		return owner.getObjectTemplate().getStatsTemplate();
	}

	@Override
	public Stat2 applyStatFunctions(StatEnum statEnum, Stat2 stat, Set<CalculationType> calculationTypes) {
		Stat2 s = super.applyStatFunctions(statEnum, stat, calculationTypes);
		owner.getAi().modifyOwnerStat(s);
		return s;
	}

	@Override
	public int getBaseAttackSpeed() {
		return owner.getObjectTemplate().getAttackSpeed();
	}

	@Override
	public Stat2 getMovementSpeed() {
		Stat2 newSpeedStat;
		if (owner.isInState(CreatureState.WEAPON_EQUIPPED)) {
			float speed;
			if (owner.getWalkerGroup() != null && !owner.getAi().isInState(AIState.FIGHT)) {
				float groupSpeed = owner.getWalkerGroup().getGroupSpeed(true);
				speed = groupSpeed > 0 ? groupSpeed : getStatsTemplate().getGroupRunSpeedFight();
			} else
				speed = getStatsTemplate().getRunSpeedFight();
			newSpeedStat = getStat(StatEnum.SPEED, Math.round(speed * 1000));
		} else if (owner.isInState(CreatureState.WALK_MODE)) {
			float speed;
			if (owner.getWalkerGroup() != null && !owner.getAi().isInState(AIState.FIGHT)) {
				float groupSpeed = owner.getWalkerGroup().getGroupSpeed(false);
				speed = groupSpeed > 0 ? groupSpeed : getStatsTemplate().getGroupWalkSpeed();
			} else
				speed = getStatsTemplate().getWalkSpeed();
			newSpeedStat = getStat(StatEnum.SPEED, Math.round(speed * 1000));
		} else {
			float multiplier = owner.isFlying() ? 1.3f : 1.0f;
			newSpeedStat = getStat(StatEnum.SPEED, Math.round(getStatsTemplate().getRunSpeed() * multiplier * 1000));
		}
		return newSpeedStat;
	}

	/**
	 * Sends the speed to the clients if it changed, e.g. when the fight speed (run_fight) switches to run speed on the way home or back to walk speed at the spawn point.
	 */
	public void updateSpeedIfChanged() {
		checkSpeedStats();
	}

	@Override
	public Stat2 getAttackRange() {
		return getStat(StatEnum.ATTACK_RANGE, owner.getObjectTemplate().getAttackRange() * 1000);
	}

	@Override
	public Stat2 getHpRegenRate() {
		int divider = 2;
		if (owner.getAbyssNpcType() != AbyssNpcType.NONE)
			divider = 4; // Abyss type related NPCs restore their health by 25%
		return getStat(StatEnum.REGEN_HP, getMaxHp().getExactCurrent() / divider);
	}

	@Override
	public Stat2 getMpRegenRate() {
		throw new IllegalStateException("No mp regen for NPC");
	}

	public int getCastSpeed() {
		return owner.getObjectTemplate().getCastSpeed();
	}

	public int getLastAttackTimeDelta() {
		return Math.round((System.currentTimeMillis() - lastAttackTime) / 1000f);
	}

	public int getLastAttackedTimeDelta() {
		return Math.round((System.currentTimeMillis() - lastAttackedTime) / 1000f);
	}

	public void renewLastAttackTime() {
		this.lastAttackTime = System.currentTimeMillis();
	}

	public void renewLastAttackedTime() {
		this.lastAttackedTime = System.currentTimeMillis();
	}

	/** @return time (epoch milliseconds) of the last normal attack the NPC completed in this fight, 0 if none */
	public long getLastAttackTime() {
		return lastAttackTime;
	}

	/** @return time (epoch milliseconds) of the last attack the NPC took in this fight, 0 if none */
	public long getLastAttackedTime() {
		return lastAttackedTime;
	}

	/** Records that the NPC received hate; the chase time limit restarts from it. */
	public void renewLastHateTime() {
		this.lastHateTime = System.currentTimeMillis();
	}

	/** @return time (epoch milliseconds) of the last hate the NPC received in this fight, 0 if none */
	public long getLastHateTime() {
		return lastHateTime;
	}

	public void setFightStartingTime() {
		this.fightStartingTime = System.currentTimeMillis();
	}

	public long getFightStartingTime() {
		return this.fightStartingTime;
	}

	/**
	 * @return next possible attack time depending on stats
	 */
	public int getNextAttackInterval() {
		long attackDelay = System.currentTimeMillis() - lastAttackTime;
		int attackSpeed = getAttackSpeed().getCurrent();
		if (attackSpeed == 0) {
			attackSpeed = 2000;
		}
		if (owner.getAi().isLogging()) {
			AILogger.info(owner.getAi(), "adelay = " + attackDelay + " aspeed = " + attackSpeed);
		}
		int nextAttack = 0;
		if (lastAttackTime == 0 && !owner.getMoveController().isInMove() && owner.getTarget() instanceof Creature
			&& PositionUtil.isInAttackRange(owner, (Creature) owner.getTarget(), getAttackRange().getCurrent() / 1000f)) {
			nextAttack = 750;
		}
		if (attackDelay < attackSpeed) {
			nextAttack = (int) (attackSpeed - attackDelay);
		}
		return nextAttack;
	}

	/** Remaining cooldown after an attack; the separate first-attack delay is planned when combat starts. */
	public int getAttackCooldownRemaining() {
		return lastAttackTime == 0 ? 0 : getNextAttackInterval();
	}

	public void renewLastSkillTime() {
		this.lastSkillTime = System.currentTimeMillis();
	}

	public void renewLastChangeTargetTime() {
		this.lastChangeTarget = System.currentTimeMillis();
	}

	public int getLastSkillTimeDelta() {
		return Math.round((System.currentTimeMillis() - lastSkillTime) / 1000f);
	}

	public int getLastChangeTargetTimeDelta() {
		return Math.round((System.currentTimeMillis() - lastChangeTarget) / 1000f);
	}

	public long getLastSkillTime() {
		return lastSkillTime;
	}

	/**
	 * @param animationEnd time (epoch milliseconds) at which the animation of the skill (cast time and animation) the NPC just started is over
	 */
	public void setAnimationEnd(long animationEnd) {
		this.animationEnd = animationEnd;
	}

	/**
	 * @return time (epoch milliseconds) until which the NPC plays the animation of its last skill and neither moves, attacks nor switches its target
	 */
	public long getAnimationEnd() {
		return animationEnd;
	}

	/**
	 * @param autoAttackAnimationEnd time (epoch milliseconds) at which the animation of the auto attack the NPC just started is over; it delays the next action but does not stop movement
	 */
	public void setAutoAttackAnimationEnd(long autoAttackAnimationEnd) {
		this.autoAttackAnimationEnd = autoAttackAnimationEnd;
	}

	/**
	 * @return time (epoch milliseconds) until which the NPC plays the animation of its last auto attack and does not attack again
	 */
	public long getAutoAttackAnimationEnd() {
		return autoAttackAnimationEnd;
	}

	public boolean canUseNextSkill() {
		return nextSkillDelay == 0 || System.currentTimeMillis() >= lastSkillTime + nextSkillDelay;
	}

	public void setNextSkillDelay(int nextSkillDelay) {
		if (nextSkillDelay == -1) // xml skills without specific times in templates
			this.nextSkillDelay = Rnd.get(3000, 9000);
		else
			this.nextSkillDelay = nextSkillDelay;
	}

	public void setLastSkill(NpcSkillEntry lastSkill) {
		this.lastSkill = lastSkill;
	}

	public NpcSkillEntry getLastSkill() {
		return lastSkill;
	}

	public final long getNextGeoZUpdate() {
		return nextGeoZUpdate;
	}

	public void setNextGeoZUpdate(long nextGeoZUpdate) {
		this.nextGeoZUpdate = nextGeoZUpdate;
	}

	public void resetFightStats() {
		lastAttackTime = 0;
		lastAttackedTime = 0;
		lastHateTime = 0;
		lastChangeTarget = 0;
		fightStartingTime = 0;
		lastSkillTime = 0;
		nextSkillDelay = 0;
		animationEnd = 0;
		autoAttackAnimationEnd = 0;
	}

	/**
	 * @return time until the npc can use a skill for the first time in this fight
	 */
	public int getInitialSkillDelay() {
		return owner.getAi().modifyInitialSkillDelay(Rnd.get(getAttackSpeed().getCurrent(), 3 * getAttackSpeed().getCurrent()));
	}
}
