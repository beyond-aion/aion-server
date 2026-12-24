package com.aionemu.gameserver.services.craft;

import static org.junit.jupiter.api.Assertions.*;

import java.io.File;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.dataholders.ProfessionExperienceTable;
import com.aionemu.gameserver.utils.xml.JAXBUtil;

class ProfessionExpServiceTest {

	@Test
	void skillExpShrinksWithSkillAdvantage() {
		assertSkillExp(0, 100, 40, 50);
		assertSkillExp(0, 200, 80, 100);
		assertSkillExp(30, 100, 10, 20);
		assertSkillExp(40, 100, 2, 10);
		assertFalse(ProfessionExpService.isTooEasy(40));
		assertTrue(ProfessionExpService.isTooEasy(41));
	}

	@Test
	void playerExpGrowsWithLevelAndSkillRank() {
		assertEquals(91, ProfessionExpService.calculateGatheringExp(1, 1, true));
		assertEquals(3790, ProfessionExpService.calculateGatheringExp(499, 399, false));
		assertEquals(11370, ProfessionExpService.calculateGatheringExp(499, 500, false));
		assertEquals(1555, ProfessionExpService.calculateCraftingExp(210, 210));
		assertEquals(2 * 3630, ProfessionExpService.calculateCraftingExp(400, 400));
	}

	@Test
	void experienceTable() {
		File xml = new File("./data/static_data/profession_experience_table.xml");
		ProfessionExperienceTable table = JAXBUtil.deserialize(xml, ProfessionExperienceTable.class, "./data/static_data/static_data.xsd");
		assertEquals(549, table.getMaxLevel());
		assertEquals(0, table.getGatheringExp(1));
		assertEquals(40, table.getCraftingExp(2));
		assertEquals(738, table.getCraftingExp(399));
		assertEquals(150, table.getGatheringExp(549));
		assertEquals(876, table.getCraftingExp(600));
	}

	private static void assertSkillExp(int skillLvlDiff, int percent, int min, int max) {
		var stats = IntStream.range(0, 5000).map(i -> ProfessionExpService.rollSkillExp(skillLvlDiff, percent)).summaryStatistics();
		assertEquals(min, stats.getMin());
		assertEquals(max, stats.getMax());
	}
}
