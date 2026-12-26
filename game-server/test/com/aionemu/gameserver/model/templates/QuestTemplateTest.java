package com.aionemu.gameserver.model.templates;

import static org.junit.jupiter.api.Assertions.*;

import java.io.StringReader;

import org.junit.jupiter.api.Test;

import jakarta.xml.bind.JAXB;

import com.aionemu.gameserver.dataholders.QuestsData;

class QuestTemplateTest {

	@Test
	void excludesMissionsAndQuestDependenciesFromSharing() {
		QuestsData quests = JAXB.unmarshal(new StringReader("""
			<quests>
				<quest id="1" category="MISSION"/>
				<quest id="2" cannot_share="true"/>
				<quest id="3"><start_conditions><finished quest_id="1"/></start_conditions></quest>
				<quest id="4"><start_conditions><unfinished>2</unfinished></start_conditions></quest>
				<quest id="5" target="ALLIANCE"/>
				<quest id="6" target="LEAGUE"/>
			</quests>
			"""), QuestsData.class);

		for (int id = 1; id <= 4; id++)
			assertFalse(quests.getQuestById(id).canShare());
		assertTrue(quests.getQuestById(5).canShare());
		assertTrue(quests.getQuestById(6).canShare());
	}
}
