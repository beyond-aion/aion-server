package com.aionemu.gameserver.model.stats.container;

import java.util.Set;
import java.util.concurrent.Future;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.AISubState;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.model.skill.NpcSkillEntry;
import com.aionemu.gameserver.model.stats.calc.Stat2;
import com.aionemu.gameserver.model.templates.npc.AbyssNpcType;
import com.aionemu.gameserver.model.templates.stats.StatsTemplate;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.utils.stats.CalculationType;

/**
 * @author xavier, Estrayl
 */
public class NpcGameStats extends CreatureGameStats<Npc> {

	/** Attack delay of an NPC whose attack speed is zero */
	private static final int DEFAULT_ATTACK_DELAY_MILLIS = 2000;

	private volatile long lastAttackTime = 0;
	private long lastAttackedTime = 0;
	private volatile long firstAttackTime = 0;
	private Future<?> attackTask;
	private volatile long animationEndTime = 0;
	private volatile long nextSkillTime = 0;
	private long lastSkillTime = 0;
	private int nextSkillDelay = 0;
	private NpcSkillEntry lastSkill = null;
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

	public void setFightStartingTime() {
		this.fightStartingTime = System.currentTimeMillis();
	}

	public long getFightStartingTime() {
		return this.fightStartingTime;
	}

	/**
	 * Replaces the pending wake-up of the NPC's attack cycle, so it never runs two attack loops at once.
	 */
	public synchronized void scheduleAttackTask(Runnable task, int delay) {
		cancelAttackTask();
		attackTask = ThreadPoolManager.getInstance().schedule(task, delay);
	}

	public synchronized void cancelAttackTask() {
		if (attackTask != null) {
			attackTask.cancel(false);
			attackTask = null;
		}
	}

	/**
	 * @return True if the auto attack is due and no skill was chosen to take its place, so it then counts as done, false otherwise
	 */
	public synchronized boolean tryStartAutoAttack() {
		if (owner.getAi().isInSubState(AISubState.CAST) || getNextAttackInterval() > 0)
			return false;
		lastAttackTime = System.currentTimeMillis();
		return true;
	}

	/**
	 * Chooses a skill to take the place of the next auto attack. Atomic with {@link #tryStartAutoAttack()}: an auto attack either started before,
	 * and the skill waits for the slot after it, or it gives way to the skill.
	 *
	 * @return True if the NPC was not waiting for a chosen skill yet
	 */
	public synchronized boolean tryChooseSkill() {
		return owner.getAi().setSubStateIfNot(AISubState.CAST);
	}

	private int getAttackDelay() {
		int attackSpeed = getAttackSpeed().getCurrent();
		return attackSpeed == 0 ? DEFAULT_ATTACK_DELAY_MILLIS : attackSpeed;
	}

	/**
	 * @return next possible attack time depending on stats
	 */
	public int getNextAttackInterval() {
		long attackDelay = System.currentTimeMillis() - lastAttackTime;
		int attackSpeed = getAttackDelay();
		if (owner.getAi().isLogging()) {
			AILogger.info(owner.getAi(), "adelay = " + attackDelay + " aspeed = " + attackSpeed);
		}
		int nextAttack = 0;
		if (lastAttackTime == 0 && !owner.getMoveController().isInMove() && owner.getTarget() instanceof Creature
			&& PositionUtil.isInAttackRange(owner, (Creature) owner.getTarget(), getAttackRange().getCurrent() / 1000f)) {
			if (firstAttackTime == 0)
				firstAttackTime = System.currentTimeMillis() + 750;
			nextAttack = (int) Math.max(0, firstAttackTime - System.currentTimeMillis());
		}
		if (attackDelay < attackSpeed) {
			nextAttack = (int) (attackSpeed - attackDelay);
		}
		return (int) Math.max(nextAttack, animationEndTime - System.currentTimeMillis());
	}

	/**
	 * Holds the next auto attack and the next skill with a cast time until the animation of the current action ends.
	 */
	public synchronized void setAnimationEndTime(long animationEndTime) {
		this.animationEndTime = Math.max(this.animationEndTime, animationEndTime);
	}

	/**
	 * Holds the next action until the animation of the skill that just ended is over, and the next skill at least for the attack delay.
	 */
	public synchronized void onSkillEnd(int recoveryMillis) {
		long now = System.currentTimeMillis();
		setAnimationEndTime(now + recoveryMillis);
		nextSkillTime = Math.max(nextSkillTime, now + Math.max(recoveryMillis, getAttackDelay()));
	}

	/**
	 * @return Milliseconds until the NPC may use the skill: after the end of the previous skill. A skill from the NPC's skill list takes the place
	 *         of the next auto attack, a skill queued by an AI script only waits for the end of the current animation.
	 */
	public int getNextSkillInterval(NpcSkillEntry skill) {
		long now = System.currentTimeMillis();
		int interval = (int) Math.max(0, nextSkillTime - now);
		return Math.max(interval, skill.isQueued() ? (int) Math.max(0, animationEndTime - now) : getNextAttackInterval());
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

	public synchronized void resetFightStats() {
		lastAttackTime = 0;
		lastAttackedTime = 0;
		lastChangeTarget = 0;
		fightStartingTime = 0;
		firstAttackTime = 0;
		cancelAttackTask();
		animationEndTime = 0;
		nextSkillTime = 0;
		lastSkillTime = 0;
		nextSkillDelay = 0;
	}

	/**
	 * @return time until the npc can use a skill for the first time in this fight
	 */
	public int getInitialSkillDelay() {
		return owner.getAi().modifyInitialSkillDelay(Rnd.get(getAttackSpeed().getCurrent(), 3 * getAttackSpeed().getCurrent()));
	}
}
