package com.aionemu.gameserver.model.skill;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.model.gameobjects.Persistable.PersistentState;

class PlayerSkillEntryTest {

	@Test
	void changedXpIsSaved() {
		PlayerSkillEntry skill = new PlayerSkillEntry(40004, 210, 100, 0, PersistentState.UPDATED);
		assertEquals(PersistentState.UPDATED, skill.getPersistentState());
		skill.setCurrentXp(145);
		assertEquals(145, skill.getCurrentXp());
		assertEquals(PersistentState.UPDATE_REQUIRED, skill.getPersistentState());
	}

	@Test
	void temporarySkillIsNeverSaved() {
		PlayerSkillEntry skill = new PlayerSkillEntry(40004, 210, 0, 0, PersistentState.NOACTION);
		skill.setCurrentXp(45);
		skill.setSkillLvl(211);
		assertEquals(PersistentState.NOACTION, skill.getPersistentState());
	}

	@Test
	void newLevelStartsWithoutXp() {
		PlayerSkillEntry skill = new PlayerSkillEntry(40004, 210, 400, 0, PersistentState.UPDATED);
		skill.setSkillLvl(211);
		assertEquals(0, skill.getCurrentXp());
		assertEquals(PersistentState.UPDATE_REQUIRED, skill.getPersistentState());
	}

	@Test
	void clientGetsXpOfCraftingSkillsOnly() {
		assertEquals(145, new PlayerSkillEntry(40004, 210, 145, 0, PersistentState.UPDATED).getProfessionFlag());
		assertEquals(1, new PlayerSkillEntry(30001, 15, 42, 0, PersistentState.UPDATED).getProfessionFlag());
	}
}
