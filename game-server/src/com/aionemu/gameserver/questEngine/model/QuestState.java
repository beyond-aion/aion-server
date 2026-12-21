package com.aionemu.gameserver.questEngine.model;

import java.sql.Timestamp;

import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.gameobjects.Persistable;
import com.aionemu.gameserver.model.templates.QuestTemplate;

/**
 * @author MrPoke, vlog, Rolandas
 */
public class QuestState implements Persistable {

	/** The flags hold a value in their low bits and the step group above it */
	private static final int STEP_GROUP_SHIFT = 6;
	private static final int FLAG_VALUE_MASK = (1 << STEP_GROUP_SHIFT) - 1;

	private int questId;
	private QuestVars questVars;
	private Integer savedProgress;
	private int questFlags;
	private QuestStatus status;
	private int completeCount;
	private int completeCountAtReset;
	private Timestamp completeTime;
	private Timestamp nextRepeatTime;
	private Integer reward;
	private int branch;
	private PersistentState persistentState;

	public QuestState(int questId, QuestStatus status, int questVars, int flags, int completeCount, Timestamp nextRepeatTime, Integer reward,
		Timestamp completeTime) {
		this.questId = questId;
		this.status = status;
		this.questVars = new QuestVars(questVars);
		this.questFlags = flags;
		this.completeCount = completeCount;
		this.nextRepeatTime = nextRepeatTime;
		this.reward = reward;
		this.completeTime = completeTime;
		this.persistentState = PersistentState.NEW;
	}

	public QuestState(int questId, QuestStatus status) {
		this(questId, status, 0, 0, status == QuestStatus.COMPLETE ? 1 : 0, null, null,
			status == QuestStatus.COMPLETE ? new Timestamp(System.currentTimeMillis()) : null);
	}

	public QuestVars getQuestVars() {
		return questVars;
	}

	public void setQuestVarById(int id, int var) {
		savedProgress = null;
		questVars.setVarById(id, var);
		setPersistentState(PersistentState.UPDATE_REQUIRED);
	}

	public int getQuestVarById(int id) {
		return questVars.getVarById(id);
	}

	/** Instance steps are visible to the client but must survive neither a disconnect nor a server restart. */
	public void setTemporaryQuestVar(int var) {
		if (savedProgress == null)
			savedProgress = questVars.getQuestVars();
		questVars.setVar(var);
	}

	public void setTemporaryQuestVarById(int id, int var) {
		if (savedProgress == null)
			savedProgress = questVars.getQuestVars();
		questVars.setVarById(id, var);
	}

	public int getPersistentQuestVar() {
		return savedProgress == null ? questVars.getQuestVars() : savedProgress;
	}

	public void setQuestVar(int var) {
		savedProgress = null;
		questVars.setVar(var);
		setPersistentState(PersistentState.UPDATE_REQUIRED);
	}

	public QuestStatus getStatus() {
		return status;
	}

	public boolean isActive() {
		return status == QuestStatus.START || status == QuestStatus.REWARD;
	}

	public void setStatus(QuestStatus status) {
		setStatus(status, true);
	}

	public void setStatus(QuestStatus status, boolean updateCompleteCountAndTime) {
		if (this.status != status)
			savedProgress = null;
		if (status == QuestStatus.COMPLETE && this.status != QuestStatus.COMPLETE && updateCompleteCountAndTime) {
			completeTime = new Timestamp(System.currentTimeMillis());
			completeCount++;
		}
		this.status = status;
		setPersistentState(PersistentState.UPDATE_REQUIRED);
	}

	public Timestamp getLastCompleteTime() {
		return completeTime;
	}

	public int getQuestId() {
		return questId;
	}

	public int getCompleteCount() {
		return completeCount;
	}

	public void setCompleteCount(int completeCount) {
		this.completeCount = completeCount;
		completeCountAtReset = Math.min(completeCountAtReset, completeCount);
		setPersistentState(PersistentState.UPDATE_REQUIRED);
	}

	/**
	 * @return How often the quest was completed since its last daily or weekly reset. For quests without a repeat time, all completions.
	 */
	public int getCompletionsSinceReset() {
		return completeCount - completeCountAtReset;
	}

	/**
	 * @return The complete count at the last daily or weekly reset of this quest, 0 for quests without a repeat time.
	 */
	public int getCompleteCountAtReset() {
		return completeCountAtReset;
	}

	public void setCompleteCountAtReset(int completeCountAtReset) {
		this.completeCountAtReset = completeCountAtReset;
		setPersistentState(PersistentState.UPDATE_REQUIRED);
	}

	/**
	 * Starts a new repeat period once the repeat time of a completed daily or weekly quest has come: the completions since the reset count from
	 * zero again. Doesn't check the max repeat count, the reset happens anyway.
	 *
	 * @return True only when this call resets the count. The previous deadline stays in the database until the next completion.
	 */
	public boolean resetRepeatPeriod(QuestTemplate template) {
		if (status != QuestStatus.COMPLETE || completeCountAtReset == completeCount)
			return false;
		if (template == null || !template.isTimeBased() || !isRepeatTimeReached())
			return false;
		setCompleteCountAtReset(completeCount);
		return true;
	}

	private boolean isRepeatTimeReached() {
		return nextRepeatTime == null || System.currentTimeMillis() >= nextRepeatTime.getTime();
	}

	public void setNextRepeatTime(Timestamp nextRepeatTime) {
		this.nextRepeatTime = nextRepeatTime;
	}

	public Timestamp getNextRepeatTime() {
		return nextRepeatTime;
	}

	public void setRewardGroup(Integer reward) {
		this.reward = reward;
		setPersistentState(PersistentState.UPDATE_REQUIRED);
	}

	/**
	 * Sets the reward group the player chose and keeps the choice as the quest branch (the group + 1).
	 */
	public void chooseReward(int rewardGroup) {
		setRewardGroup(rewardGroup);
		setBranch(rewardGroup + 1);
	}

	/**
	 * @return The choice some quests remember, such as the reward or class the player took. The client keeps it with the quest, other quests can
	 *         check it after this one is finished. 0 if not set.
	 */
	public int getBranch() {
		return branch;
	}

	public void setBranch(int branch) {
		this.branch = branch;
		setPersistentState(PersistentState.UPDATE_REQUIRED);
	}

	/**
	 * @return The reward group or null if not set
	 */
	public Integer getRewardGroup() {
		return reward;
	}

	/**
	 * @return True, if the quest is not active or is complete and can currently be repeated.
	 */
	public boolean isStartable() {
		return status == QuestStatus.COMPLETE && canRepeat();
	}

	public boolean canRepeat() {
		QuestTemplate template = DataManager.QUEST_DATA.getQuestById(questId);
		if (completeCount >= template.getMaxRepeatCount() && template.getMaxRepeatCount() != 255)
			return false;
		return !template.isTimeBased() || isRepeatTimeReached();
	}

	@Override
	public PersistentState getPersistentState() {
		return persistentState;
	}

	@Override
	@SuppressWarnings("fallthrough")
	public void setPersistentState(PersistentState persistentState) {
		switch (persistentState) {
			case DELETED:
				if (this.persistentState == PersistentState.NEW)
					this.persistentState = PersistentState.NOACTION;
				else
					this.persistentState = PersistentState.DELETED;
				break;
			case UPDATE_REQUIRED:
				if (this.persistentState == PersistentState.NEW)
					break;
			default:
				this.persistentState = persistentState;
		}
	}

	/**
	 * Possibly it is the second set of quest vars, now are named as flags
	 *
	 * @return the questFlags
	 */
	public int getFlags() {
		return questFlags;
	}

	/** @return The value stored in the flag bits, without the step group above them. */
	public int getFlagValue() {
		return questFlags & FLAG_VALUE_MASK;
	}

	/**
	 * Possibly it is the second set of quest vars, now are named as flags
	 * 
	 * @param questFlags
	 *          the questFlags to set
	 */
	public void setFlags(int questFlags) {
		this.questFlags = questFlags;
		setPersistentState(PersistentState.UPDATE_REQUIRED);
	}

	public int getStepGroup() {
		return questFlags >> STEP_GROUP_SHIFT;
	}

	public void setStepGroup(int groupNumber) {
		setFlags(groupNumber << STEP_GROUP_SHIFT);
	}
}
