package com.aionemu.gameserver.model.stats.container;

import java.util.Objects;
import java.util.concurrent.Future;

import com.aionemu.gameserver.configs.main.CustomConfig;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.stats.calc.Stat2;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ATTACK_STATUS;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ATTACK_STATUS.LOG;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ATTACK_STATUS.TYPE;
import com.aionemu.gameserver.services.LifeStatsRestoreService;
import com.aionemu.gameserver.skillengine.effect.AbnormalState;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.utils.PacketSendUtility;

/**
 * @author ATracer
 */
public abstract class CreatureLifeStats<T extends Creature> {

	private int currentHp;
	private int cachedMaxHp;
	private boolean cachedMaxHpAbsolute;
	private int currentMp;
	private int cachedMaxMp;
	private boolean cachedMaxMpAbsolute;
	/**
	 * Number of hits in flight that were lethal when they were calculated. Every hit that raised it lowers it again when it lands or is dropped,
	 * whatever the outcome.
	 */
	private int pendingLethalHits;
	protected final T owner;
	protected final Object restoreLock = new Object();
	protected Future<?> lifeRestoreTask;

	public CreatureLifeStats(T owner) {
		this.owner = owner;
		currentHp = cachedMaxHp = getMaxHp();
		currentMp = cachedMaxMp = getMaxMp();
	}

	public T getOwner() {
		return owner;
	}

	public int getCurrentHp() {
		return currentHp;
	}

	public int getCurrentMp() {
		return currentMp;
	}

	public int getMaxHp() {
		return getOwner().getGameStats().getMaxHp().getCurrent();
	}

	public int getMaxMp() {
		return getOwner().getGameStats().getMaxMp().getCurrent();
	}

	public boolean isDead() {
		return currentHp == 0;
	}

	/**
	 * @return True if the creature is dead or a lethal hit is already on its way. Such a creature must neither act nor be targeted normally.
	 */
	public boolean isDeadOrDoomed() {
		return isDead() || isDoomed();
	}

	/**
	 * @return True if an in-flight hit is lethal and this creature is treated as dead before the hit lands. A doomed creature cannot act, cannot be
	 *         targeted by single target skills and cannot be healed, so the hit is certain to kill it. Always false when
	 *         {@link CustomConfig#DEATH_AT_HITTIME} is enabled.
	 */
	public boolean isDoomed() {
		return pendingLethalHits > 0;
	}

	/**
	 * Marks this creature as doomed if the given damage will kill it. Must be called when the damage is calculated, and a successful call must be
	 * paired with {@link #releaseLethalHit()} once the damage has landed or was dropped.
	 *
	 * @return True if the hit was latched and must be released later
	 */
	public boolean latchLethalHit(Creature attacker, int damage) {
		if (CustomConfig.DEATH_AT_HITTIME || damage <= 0 || getOwner().isInvulnerable())
			return false;
		if (getOwner() instanceof Player player && player.isDueling(attacker)) // losing a duel is not death, the loser stays controllable
			return false;
		synchronized (this) {
			if (isDead() || damage < currentHp)
				return false;
			pendingLethalHits++;
			return true;
		}
	}

	/**
	 * Releases a latch taken by {@link #latchLethalHit(Creature, int)}, after its damage was applied or dropped.
	 */
	public void releaseLethalHit() {
		synchronized (this) {
			if (pendingLethalHits > 0) // death resets the count, so hits which land on a dead creature find it at 0
				pendingLethalHits--;
		}
	}

	/**
	 * This method is called whenever caller wants to absorb creatures' HP
	 * 
	 * @param type
	 *          attack type (see {@link SM_ATTACK_STATUS.TYPE}), if null, no {@link SM_ATTACK_STATUS} packet will be sent
	 * @param value
	 *          hp to subtract
	 * @param skillId
	 *          skillId (0 if none)
	 * @param log
	 *          log type (see {@link SM_ATTACK_STATUS.LOG}) for the attack status packet to be sent
	 * @param attacker
	 *          attacking creature or self
	 * @return The HP that this creature has left. If 0, the creature died.
	 */
	public int reduceHp(TYPE type, int value, int skillId, LOG log, Creature attacker) {
		return reduceHp(type, value, skillId, log, attacker, false);
	}

	public int reduceHp(TYPE type, int value, int skillId, LOG log, Creature attacker, boolean criticalHit) {
		Objects.requireNonNull(attacker, "attacker");
		if (getOwner().isInvulnerable())
			return currentHp;

		int previousHp, newHp;
		synchronized (this) {
			if (isDead())
				return 0;

			previousHp = currentHp;
			int minHp = type == TYPE.USED_HP ? 1 : 0; // a skill cost drains its caster down to 1 hp, it never kills him
			currentHp = newHp = Math.clamp(currentHp - value, minHp, currentHp);
			if (isDead()) {
				currentMp = 0;
				pendingLethalHits = 0;
			}
		}

		if (newHp != previousHp || skillId != 0)
			sendAttackStatusPacketUpdate(type, previousHp - newHp, skillId, log, criticalHit);
		if (newHp != previousHp)
			onHpChanged(type, previousHp, newHp, attacker);
		return newHp;
	}

	/**
	 * This method is called whenever caller wants to absorb creatures's MP
	 * 
	 * @param type
	 *          - attack type (see {@link SM_ATTACK_STATUS.TYPE}), if null, no {@link SM_ATTACK_STATUS} packet will be sent
	 * @param value
	 *          - hp to subtract
	 * @param skillId
	 *          - skillId (0 if none)
	 * @param log
	 *          - log type (see {@link SM_ATTACK_STATUS.LOG}) for the attack status packet to be sent
	 * @return The MP that this creature has left.
	 */
	public int reduceMp(TYPE type, int value, int skillId, LOG log) {
		int previousMp, newMp;
		synchronized (this) {
			if (isDead())
				return 0;

			previousMp = currentMp;
			currentMp = newMp = Math.clamp(currentMp - value, 0, currentMp);
		}

		if (newMp != previousMp || skillId != 0)
			sendAttackStatusPacketUpdate(type, previousMp - newMp, skillId, log);
		if (newMp != previousMp)
			onMpChanged(type, previousMp, newMp);
		return newMp;
	}

	protected void sendAttackStatusPacketUpdate(TYPE type, int value, int skillId, LOG log) {
		sendAttackStatusPacketUpdate(type, value, skillId, log, false);
	}

	protected void sendAttackStatusPacketUpdate(TYPE type, int value, int skillId, LOG log, boolean criticalHit) {
		if (type != null)
			PacketSendUtility.broadcastToSightedPlayers(owner, new SM_ATTACK_STATUS(owner, type, skillId, value, log, criticalHit), true);
	}

	/**
	 * This method is called whenever caller wants to restore creatures's HP
	 * 
	 * @return currentHp
	 */
	public int increaseHp(TYPE type, int value) {
		return increaseHp(type, value, getOwner(), 0, LOG.REGULAR);
	}

	public int increaseHp(TYPE type, int value, Creature effector) {
		return increaseHp(type, value, effector, 0, LOG.REGULAR);
	}

	public int increaseHp(TYPE type, int value, Effect effect, LOG log) {
		return increaseHp(type, value, effect.getEffector(), effect.getSkillId(), log);
	}

	private int increaseHp(TYPE type, int value, Creature effector, int skillId, LOG log) {
		if (value < 0) // some skills reduce hp via a negative heal (e.g. 3732 Spirit Absorption)
			return reduceHp(type, -value, skillId, log, effector);

		if (getOwner().getEffectController().isAbnormalSet(AbnormalState.DISEASE) || isDoomed()) // a doomed creature cannot be healed
			return currentHp;

		return addCurrentHp(type, value, effector, skillId, log, true);
	}

	private int addCurrentHp(TYPE type, int value, Creature effector, int skillId, LOG log, boolean reportAmount) {
		int previousHp, newHp;
		synchronized (this) {
			if (isDead())
				return 0;

			previousHp = currentHp;
			currentHp = newHp = Math.min(currentHp + value, getMaxHp());
		}

		if (newHp != previousHp || skillId != 0) {
			if (reportAmount)
				sendAttackStatusPacketUpdate(type, newHp - previousHp, skillId, log);
			else // A zero change refreshes the bar without reporting a heal in the combat log.
				sendAttackStatusPacketUpdate(TYPE.REGULAR, 0, skillId, log);
		}
		if (newHp != previousHp)
			onHpChanged(type, previousHp, newHp, effector == null ? getOwner() : effector);
		return newHp;
	}

	/**
	 * This method is called whenever caller wants to restore creatures's MP
	 * 
	 * @param value
	 * @return currentMp
	 */
	public int increaseMp(int value) {
		return increaseMp(null, value, 0, null);
	}

	/**
	 * Applies the current HP grant of an absolute stat set independently of healing restrictions.
	 */
	public void grantHp(int value) {
		if (value > 0)
			addCurrentHp(TYPE.REGULAR, value, getOwner(), 0, LOG.REGULAR, false);
	}

	public int increaseMp(TYPE type, int value, int skillId, LOG log) {
		int previousMp, newMp;
		synchronized (this) {
			if (isDead())
				return 0;

			previousMp = currentMp;
			currentMp = newMp = Math.max(currentMp, Math.min(currentMp + value, getMaxMp()));
		}

		if (newMp != previousMp || skillId != 0)
			sendAttackStatusPacketUpdate(type, newMp - previousMp, skillId, log);
		if (newMp != previousMp)
			onMpChanged(type, previousMp, newMp);
		return currentMp;
	}

	/**
	 * Restores HP with value set as HP_RESTORE_TICK
	 */
	public final void restoreHp() {
		increaseHp(TYPE.NATURAL_HP, getOwner().getGameStats().getHpRegenRate().getCurrent());
	}

	/**
	 * Restores HP with value set as MP_RESTORE_TICK
	 */
	public final void restoreMp() {
		increaseMp(TYPE.NATURAL_MP, getOwner().getGameStats().getMpRegenRate().getCurrent(), 0, LOG.REGULAR);
	}

	/**
	 * Will trigger restore task if not already
	 */
	public void triggerRestoreTask() {
		synchronized (restoreLock) {
			if (lifeRestoreTask == null && !isDead()) {
				lifeRestoreTask = LifeStatsRestoreService.getInstance().scheduleRestoreTask(this);
			}
		}

	}

	/**
	 * Cancel currently running restore task
	 */
	public void cancelRestoreTask() {
		synchronized (restoreLock) {
			if (lifeRestoreTask != null) {
				lifeRestoreTask.cancel(false);
				lifeRestoreTask = null;
			}
		}
	}

	public boolean isFullyRestoredHpMp() {
		return getMaxHp() == currentHp && getMaxMp() == currentMp;
	}

	public boolean isFullyRestoredHp() {
		return getMaxHp() == currentHp;
	}

	public boolean isFullyRestoredMp() {
		return getMaxMp() == currentMp;
	}

	/**
	 * The purpose of this method is synchronize current HP and MP with updated MAXHP and MAXMP stats This method should be called only on creature load
	 * to game or player level up
	 */
	public void synchronizeWithMaxStats() {
		synchronized (this) {
			cachedMaxHp = getMaxHp();
			cachedMaxMp = getMaxMp();
		}
		if (currentHp != cachedMaxHp)
			setCurrentHp(cachedMaxHp);
		if (currentMp != cachedMaxMp)
			setCurrentMp(cachedMaxMp);
	}

	/**
	 * The purpose of this method is synchronize current HP and MP with MAXHP and MAXMP when max stats were decreased below current level
	 */
	public void updateCurrentStats() {
		int maxHp = getMaxHp();
		if (maxHp < currentHp)
			currentHp = maxHp;

		int maxMp = getMaxMp();
		if (maxMp < currentMp)
			currentMp = maxMp;
	}

	/**
	 * @return HP percentage 0 - 100 (minimum 1% while alive)
	 */
	public int getHpPercentage() {
		if (currentHp == 0)
			return 0;
		return Math.max(1, (int) (100f * currentHp / getMaxHp()));
	}

	/**
	 * @return MP percentage 0 - 100
	 */
	public int getMpPercentage() {
		return (int) (100f * currentMp / getMaxMp());
	}

	protected void onHpChanged(TYPE type, int previousHp, int newHp, Creature effector) {
		if (newHp == 0)
			getOwner().getController().onDie(effector);
		getOwner().getObserveController().notifyHPChangeObservers(newHp);
	}

	protected void onMpChanged(TYPE type, int previousMp, int newMp) {
	}

	public int getMaxFp() {
		return 0;
	}

	public int getCurrentFp() {
		return 0;
	}

	/**
	 * Cancel all tasks when player logout
	 */
	public void cancelAllTasks() {
		cancelRestoreTask();
	}

	/**
	 * This method can be used to fully restore owners HP and remove dead state of lifestats
	 */
	public void setCurrentHpPercent(int hpPercent) {
		setCurrentHp((int) ((long) getMaxHp() * hpPercent / 100));
	}

	/**
	 * Sets the current HP without notifying observers
	 */
	public final void setCurrentHp(int hp) {
		setCurrentHp(hp, owner);
	}

	public final void setCurrentHp(int hp, Creature effector) {
		int previousHp, newHp;
		synchronized (this) {
			previousHp = currentHp;
			int maxHp = getMaxHp();
			currentHp = newHp = Math.clamp(hp, 0, maxHp);
			if (previousHp == 0 || newHp == 0) {
				cachedMaxHp = maxHp;
				cachedMaxMp = getMaxMp();
			}
			if (newHp == 0)
				pendingLethalHits = 0;
		}
		if (newHp != previousHp) {
			// broadcast current hp percentage to others
			PacketSendUtility.broadcastToSightedPlayers(owner, new SM_ATTACK_STATUS(owner, TYPE.HP, 0, 0, LOG.REGULAR));
			onHpChanged(TYPE.HP, previousHp, newHp, effector);
		}
	}

	public final void setCurrentMp(int value) {
		int previousMp, newMp;
		synchronized (this) {
			if (isDead())
				return;
			previousMp = currentMp;
			currentMp = newMp = Math.clamp(value, 0, getMaxMp());
		}
		if (newMp != previousMp) {
			PacketSendUtility.broadcastToSightedPlayers(owner, new SM_ATTACK_STATUS(owner, TYPE.HEAL_MP, 0, 0, LOG.MPHEAL));
			onMpChanged(TYPE.HEAL_MP, previousMp, newMp);
		}
	}

	/**
	 * This method can be used to fully restore owners MP
	 */
	public final void setCurrentMpPercent(int mpPercent) {
		setCurrentMp((int) ((long) getMaxMp() * mpPercent / 100));
	}

	public void onStatsChange(Effect effect) {
		if (isDead())
			return;
		checkMaxHPChanged(effect == null ? owner : effect.getEffector());
		checkMaxMPChanged();
	}

	private void checkMaxHPChanged(Creature effector) {
		int newHp;
		boolean maxChanged;
		synchronized (this) {
			newHp = currentHp;
			Stat2 maxHp = owner.getGameStats().getMaxHp();
			int currentMaxHp = maxHp.getCurrent();
			// an absolute maximum replaces the old one, so the current HP only has to fit into it instead of being scaled
			boolean absoluteChange = cachedMaxHpAbsolute || maxHp.isAbsolute();
			cachedMaxHpAbsolute = maxHp.isAbsolute();
			maxChanged = cachedMaxHp != currentMaxHp;
			if (maxChanged) {
				newHp = absoluteChange || cachedMaxHp == 0 ? Math.min(currentHp, currentMaxHp)
					: Math.clamp(currentHp + (int) ((long) currentHp * (currentMaxHp - cachedMaxHp) / cachedMaxHp), 1, currentMaxHp);
				cachedMaxHp = currentMaxHp;
			}
		}
		if (newHp != currentHp)
			setCurrentHp(newHp, effector);
		// the restore task stops once HP is full, so a maximum that grew leaves it idle until the next damage
		if (maxChanged && !isDead() && currentHp < getMaxHp())
			triggerRestoreTask();
	}

	private void checkMaxMPChanged() {
		int newMp;
		boolean maxChanged;
		synchronized (this) {
			newMp = currentMp;
			Stat2 maxMp = owner.getGameStats().getMaxMp();
			int currentMaxMp = maxMp.getCurrent();
			boolean absoluteChange = cachedMaxMpAbsolute || maxMp.isAbsolute();
			cachedMaxMpAbsolute = maxMp.isAbsolute();
			maxChanged = cachedMaxMp != currentMaxMp;
			if (maxChanged) {
				newMp = absoluteChange || cachedMaxMp == 0 ? Math.min(currentMp, currentMaxMp)
					: Math.clamp(currentMp + (int) ((long) currentMp * (currentMaxMp - cachedMaxMp) / cachedMaxMp), 0, currentMaxMp);
				cachedMaxMp = currentMaxMp;
			}
		}
		if (newMp != currentMp)
			setCurrentMp(newMp);
		if (maxChanged && currentMp < getMaxMp())
			triggerRestoreTask();
	}
}
