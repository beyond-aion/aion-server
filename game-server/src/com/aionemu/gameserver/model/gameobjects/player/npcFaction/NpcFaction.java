package com.aionemu.gameserver.model.gameobjects.player.npcFaction;

import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.gameobjects.Persistable;

/**
 * @author MrPoke
 */
public class NpcFaction implements Persistable {

	private int id;
	private int time;
	private boolean active;
	private boolean mentor;
	private ENpcFactionQuestState state;
	private int questId;
	private PersistentState persistentState;

	public NpcFaction(int id, int time, boolean active, ENpcFactionQuestState state, int questId) {
		this.id = id;
		this.time = time;
		this.active = active;
		this.state = state;
		this.mentor = DataManager.NPC_FACTIONS_DATA.getNpcFactionById(id).isMentor();
		this.questId = questId;
		this.persistentState = PersistentState.NEW;
	}

	public int getId() {
		return id;
	}

	public int getTime() {
		return time;
	}

	public boolean isActive() {
		return active;
	}

	public boolean isMentor() {
		return mentor;
	}

	public ENpcFactionQuestState getState() {
		return state;
	}

	public void setTime(int time) {
		this.time = time;
		setPersistentState(PersistentState.UPDATE_REQUIRED);
	}

	public void setActive(boolean active) {
		this.active = active;
		setPersistentState(PersistentState.UPDATE_REQUIRED);
	}

	public void setState(ENpcFactionQuestState state) {
		setPersistentState(PersistentState.UPDATE_REQUIRED);
		this.state = state;
	}

	public int getQuestId() {
		return questId;
	}

	public void setQuestId(int questId) {
		this.questId = questId;
		setPersistentState(PersistentState.UPDATE_REQUIRED);
	}

	@Override
	public PersistentState getPersistentState() {
		return persistentState;
	}

	@Override
	public void setPersistentState(PersistentState persistentState) {
		switch (persistentState) {
			case DELETED:
				if (this.persistentState == PersistentState.NEW)
					this.persistentState = PersistentState.NOACTION;
				else
					this.persistentState = PersistentState.DELETED;
				break;
			case UPDATE_REQUIRED:
				if (this.persistentState != PersistentState.NEW)
					this.persistentState = PersistentState.UPDATE_REQUIRED;
				break;
			case NOACTION:
				break;
			default:
				this.persistentState = persistentState;
		}
	}

}
