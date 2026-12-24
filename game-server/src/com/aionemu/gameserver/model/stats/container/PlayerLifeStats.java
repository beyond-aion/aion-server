package com.aionemu.gameserver.model.stats.container;

import java.util.concurrent.Future;

import com.aionemu.gameserver.configs.administration.AdminConfig;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ATTACK_STATUS.LOG;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ATTACK_STATUS.TYPE;
import com.aionemu.gameserver.network.aion.serverpackets.SM_FLY_TIME;
import com.aionemu.gameserver.network.aion.serverpackets.SM_STATUPDATE_HP;
import com.aionemu.gameserver.network.aion.serverpackets.SM_STATUPDATE_MP;
import com.aionemu.gameserver.services.LifeStatsRestoreService;
import com.aionemu.gameserver.taskmanager.tasks.TeamStatUpdater;
import com.aionemu.gameserver.utils.PacketSendUtility;

/**
 * @author ATracer, sphinx
 */
public class PlayerLifeStats extends CreatureLifeStats<Player> {

	private final Object fpLock = new Object();
	private int flightReducePeriod = 2;
	private int flightReduceValue = 1;
	private int currentFp;
	private Future<?> flyRestoreTask;
	private Future<?> flyReduceTask;

	public PlayerLifeStats(Player owner) {
		super(owner);
		this.currentFp = owner.getGameStats().getFlyTime().getCurrent();
	}

	@Override
	protected void onHpChanged(TYPE type, int previousHp, int newHp, Creature effector) {
		if (isFullyRestoredHp()) // FIXME: Temp Fix: Reset aggro list when hp is full
			owner.getAggroList().clear();
		if (owner.isSpawned()) {
			sendHpPacketUpdate();
			sendGroupPacketUpdate();
			if (newHp < previousHp)
				interruptOnDamage(type);
			if (previousHp == 0 || newHp < previousHp)
				triggerRestoreTask();
			if (previousHp == 0)
				triggerFpRestore();
		}
		super.onHpChanged(type, previousHp, newHp, effector);
	}

	@Override
	protected void onMpChanged(TYPE type, int previousMp, int newMp) {
		super.onMpChanged(type, previousMp, newMp);
		if (owner.isSpawned()) {
			sendMpPacketUpdate();
			sendGroupPacketUpdate();
			if (newMp < previousMp) {
				interruptOnDamage(type);
				triggerRestoreTask();
			}
		}
	}

	/**
	 * Ends spawn protection and cancels active player actions on HP/MP loss from any damage source (excludes skill costs). Damage other than drowning
	 * or a fall also temporarily blocks bind point teleports.
	 */
	private void interruptOnDamage(TYPE type) {
		if (type == TYPE.HP || type == TYPE.HEAL_MP || type == TYPE.USED_HP || type == TYPE.USED_MP)
			return;
		owner.getController().interruptActionsExceptSkill();
		if (type != TYPE.DROWNING && type != TYPE.FALL_DAMAGE)
			owner.getHotspot().blockUseForTenSeconds();
	}

	private void sendGroupPacketUpdate() {
		if (owner.isInTeam())
			TeamStatUpdater.getInstance().add(owner);
	}

	@Override
	public void synchronizeWithMaxStats() {
		if (isDead())
			return;

		super.synchronizeWithMaxStats();
		currentFp = getMaxFp();

		if (owner.isSpawned()) {
			sendFpPacketUpdate();
		}
	}

	@Override
	public void updateCurrentStats() {
		super.updateCurrentStats();

		if (!isFullyRestoredHpMp())
			triggerRestoreTask();

		if (getMaxFp() < currentFp)
			currentFp = getMaxFp();

		if (owner.getFlyState() == 0 && !owner.isInSprintMode())
			triggerFpRestore();
	}

	private void sendHpPacketUpdate() {
		PacketSendUtility.sendPacket(owner, new SM_STATUPDATE_HP(getCurrentHp(), getMaxHp()));
	}

	private void sendMpPacketUpdate() {
		PacketSendUtility.sendPacket(owner, new SM_STATUPDATE_MP(getCurrentMp(), getMaxMp()));
	}

	@Override
	public int getCurrentFp() {
		return this.currentFp;
	}

	@Override
	public int getMaxFp() {
		return owner.getGameStats().getFlyTime().getCurrent();
	}

	/**
	 * @return FP percentage 0 - 100
	 */
	public int getFpPercentage() {
		return 100 * currentFp / getMaxFp();
	}

	/**
	 * This method is called whenever caller wants to restore creatures' FP
	 */
	public int increaseFp(TYPE type, int value, int skillId, LOG log) {
		return increaseFp(type, value, skillId, log, true);
	}

	private int increaseFp(TYPE type, int value, int skillId, LOG log, boolean reportAmount) {
		synchronized (fpLock) {
			if (isDead()) {
				return 0;
			}
			int newFp = this.currentFp + value;
			if (newFp > getMaxFp()) {
				newFp = getMaxFp();
				value = getMaxFp() - this.currentFp;
			}
			if (currentFp != newFp) {
				this.currentFp = newFp;
				if (reportAmount)
					onIncreaseFp(type, value, skillId, log);
				else if (owner.isSpawned())
					sendFpPacketUpdate();
			}
		}

		return currentFp;

	}

	/**
	 * Adds the one-time flight time of an absolute stat set. Only the bar is refreshed, the amount is not reported to the combat log.
	 */
	public void grantFp(int value) {
		if (value > 0)
			increaseFp(TYPE.REGULAR, value, 0, LOG.REGULAR, false);
	}

	/**
	 * This method is called whenever caller wants to reduce creatures' FP
	 * 
	 * @return Current flight points
	 */
	public int reduceFp(TYPE type, int value, int skillId, LOG log) {
		synchronized (fpLock) {
			int newFp = this.currentFp - value;

			if (newFp < 0) {
				newFp = 0;
				value = this.currentFp;
			}

			this.currentFp = newFp;
		}

		onReduceFp(type, value, skillId, log);

		return currentFp;
	}

	public int setCurrentFp(int value) {
		synchronized (fpLock) {
			int newFp = value;

			if (newFp < 0)
				newFp = 0;

			this.currentFp = newFp;
		}

		onReduceFp(null, value, 0, null);

		return currentFp;
	}

	protected void onIncreaseFp(TYPE type, int value, int skillId, LOG log) {
		if (value > 0) {
			sendAttackStatusPacketUpdate(type, value, skillId, log);
			sendFpPacketUpdate();
		}
	}

	protected void onReduceFp(TYPE type, int value, int skillId, LOG log) {
		sendAttackStatusPacketUpdate(type, value, skillId, log);
		sendFpPacketUpdate();
	}

	/**
	 * Keeps the flight time in proportion to a changed maximum, or only caps it when an absolute stat set starts or ends.
	 */
	public void onMaxFpChanged(int oldMaxFp, int newMaxFp, boolean scale) {
		synchronized (fpLock) {
			int fp = scale ? currentFp + (int) (currentFp * (newMaxFp - oldMaxFp) / (float) oldMaxFp) : currentFp;
			currentFp = Math.clamp(fp, 0, newMaxFp);
		}
		if (owner.isSpawned())
			sendFpPacketUpdate();
		if (owner.getFlyState() == 0 && !owner.isInSprintMode())
			triggerFpRestore();
	}

	public void sendFpPacketUpdate() {
		PacketSendUtility.sendPacket(owner, new SM_FLY_TIME(currentFp, getMaxFp()));
	}

	/**
	 * this method should be used only on FlyTimeRestoreService
	 */
	public void restoreFp() {
		// how much fly time restoring per 6 second.
		increaseFp(TYPE.NATURAL_FP, 3, 0, LOG.REGULAR);
	}

	public void specialrestoreFp() {
		if (owner.getGameStats().getStat(StatEnum.REGEN_FP, 0).getCurrent() != 0)
			increaseFp(TYPE.NATURAL_FP, owner.getGameStats().getStat(StatEnum.REGEN_FP, 0).getCurrent() / 3, 0, LOG.REGULAR);
	}

	public void triggerFpRestore() {
		synchronized (restoreLock) {
			cancelFpReduce();
			if (flyRestoreTask == null && !isDead() && !isFlyTimeFullyRestored()) {
				flyRestoreTask = LifeStatsRestoreService.getInstance().scheduleFpRestoreTask(this);
			}
		}
	}

	public void cancelFpRestore() {
		synchronized (restoreLock) {
			if (flyRestoreTask != null && !flyRestoreTask.isCancelled()) {
				flyRestoreTask.cancel(false);
				flyRestoreTask = null;
			}
		}
	}

	public void triggerFpReduce() {
		if (owner.hasAccess(AdminConfig.UNLIMITED_FLIGHT_TIME) || isDead())
			return;
		synchronized (restoreLock) {
			if (owner.isInSprintMode()) {
				flightReduceValue = owner.ride.getCostFp();
				flightReducePeriod = 1;
			} else if (owner.isFlying()) {
				boolean isInFlyArea = owner.isInsideFlyZone();
				flightReduceValue = isInFlyArea ? 1 : 2;
				flightReducePeriod = isInFlyArea && owner.isInGlidingState() ? 2 : 1;
			} else {
				return;
			}
			cancelFpRestore();
			if (flyReduceTask == null && !isDead())
				flyReduceTask = LifeStatsRestoreService.getInstance().scheduleFpReduceTask(this);
		}
	}

	public void cancelFpReduce() {
		synchronized (restoreLock) {
			if (flyReduceTask != null && !flyReduceTask.isCancelled()) {
				flyReduceTask.cancel(false);
				flyReduceTask = null;
			}
		}
	}

	public boolean isFlyTimeFullyRestored() {
		return getMaxFp() == currentFp;
	}

	@Override
	public void cancelAllTasks() {
		super.cancelAllTasks();
		cancelFpReduce();
		cancelFpRestore();
	}

	public int getFlightReducePeriod() {
		return flightReducePeriod;
	}

	public int getFlightReduceValue() {
		return flightReduceValue;
	}
}
