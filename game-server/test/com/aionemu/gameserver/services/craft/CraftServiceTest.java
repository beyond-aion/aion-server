package com.aionemu.gameserver.services.craft;

import static org.junit.jupiter.api.Assertions.*;

import java.io.StringReader;
import java.util.Map;
import java.util.Set;

import javax.xml.transform.stream.StreamSource;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.model.templates.recipe.ComponentsData;
import com.aionemu.gameserver.model.templates.recipe.RecipeTemplate;

import jakarta.xml.bind.JAXBContext;

class CraftServiceTest {

	@Test
	void countsOfRepeatedComponentsAreSummedUp() throws Exception {
		RecipeTemplate recipe = recipe("<component quantity=\"10\" itemid=\"1\"/><component quantity=\"7\" itemid=\"1\"/>");
		ComponentsData components = recipe.getComponents().getFirst();
		assertEquals(Map.of(1, 17), CraftService.getRequiredItems(components, 0));
		assertEquals(Map.of(1, 17, 2, 1), CraftService.getRequiredItems(components, 2));
	}

	@Test
	void componentSetNeedsAllItsItems() throws Exception {
		RecipeTemplate recipe = recipe("<component quantity=\"5\" itemid=\"1\"/><component quantity=\"5\" itemid=\"2\"/>",
			"<component quantity=\"5\" itemid=\"1\"/><component quantity=\"5\" itemid=\"3\"/>");
		assertSame(recipe.getComponents().get(0), CraftService.findComponents(recipe, Set.of(1, 2)));
		assertSame(recipe.getComponents().get(1), CraftService.findComponents(recipe, Set.of(1, 3)));
		assertNull(CraftService.findComponents(recipe, Set.of(1)));
		assertNull(CraftService.findComponents(recipe, Set.of()));
	}

	@Test
	void toolsBelongToOneSkill() {
		assertEquals(40007, CraftService.getToolSkillId(150000013));
		assertEquals(40002, CraftService.getToolSkillId(150000027));
		assertEquals(0, CraftService.getToolSkillId(150000001));
	}

	private static RecipeTemplate recipe(String... componentSets) throws Exception {
		StringBuilder xml = new StringBuilder("<recipe>");
		for (String components : componentSets)
			xml.append("<components_data>").append(components).append("</components_data>");
		xml.append("</recipe>");
		return JAXBContext.newInstance(RecipeTemplate.class).createUnmarshaller()
			.unmarshal(new StreamSource(new StringReader(xml.toString())), RecipeTemplate.class).getValue();
	}
}
