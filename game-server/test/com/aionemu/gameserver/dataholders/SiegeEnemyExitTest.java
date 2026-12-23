package com.aionemu.gameserver.dataholders;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.geom.Path2D;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

class SiegeEnemyExitTest {

	private static final Path STATIC_DATA = Path.of("data/static_data");
	/** Panesterra fortresses are fought over by teams, their players are sent home by the Panesterra service. */
	private static final Set<String> PANESTERRA_FORTRESSES = Set.of("10111", "10211", "10311", "10411");

	@Test
	void enemiesOfBothRacesLeaveEverySiegeLocation() throws Exception {
		Map<String, List<Path2D>> fortZones = new HashMap<>();
		int checked = 0;
		for (Element location : elements(STATIC_DATA.resolve("siege/siege_locations.xml"), "siege_location")) {
			String id = location.getAttribute("id"), type = location.getAttribute("type");
			if (!type.equals("FORTRESS") && !type.equals("OUTPOST") || PANESTERRA_FORTRESSES.contains(id))
				continue;
			String worldId = location.getAttribute("world");
			if (!fortZones.containsKey(id))
				loadFortZones(worldId, fortZones);
			assertTrue(fortZones.containsKey(id), "No zone for " + id);
			List<Element> exits = elements(location.getElementsByTagName("enemy_exit"));
			for (String race : List.of("ELYOS", "ASMODIANS"))
				assertTrue(exits.stream().anyMatch(e -> !e.hasAttribute("race") || e.getAttribute("race").equals(race)), id + " has no exit for " + race);
			for (Element exit : exits) {
				double x = Double.parseDouble(exit.getAttribute("x")), y = Double.parseDouble(exit.getAttribute("y"));
				assertTrue(fortZones.get(id).stream().noneMatch(zone -> zone.contains(x, y)), "Exit " + x + ", " + y + " is inside " + id);
			}
			checked++;
		}
		assertEquals(16, checked);
	}

	private static void loadFortZones(String worldId, Map<String, List<Path2D>> fortZones) throws Exception {
		for (Element zone : elements(STATIC_DATA.resolve("zones/zones_" + worldId + ".xml"), "zone")) {
			if (!zone.getAttribute("zone_type").equals("FORT"))
				continue;
			Path2D area = new Path2D.Double();
			for (Element point : elements(zone.getElementsByTagName("point"))) {
				double x = Double.parseDouble(point.getAttribute("x")), y = Double.parseDouble(point.getAttribute("y"));
				if (area.getCurrentPoint() == null)
					area.moveTo(x, y);
				else
					area.lineTo(x, y);
			}
			area.closePath();
			for (String siegeId : zone.getAttribute("siege_id").split(" "))
				fortZones.computeIfAbsent(siegeId, _ -> new ArrayList<>()).add(area);
		}
	}

	private static List<Element> elements(Path file, String tagName) throws Exception {
		return elements(DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file.toFile()).getElementsByTagName(tagName));
	}

	private static List<Element> elements(NodeList nodes) {
		List<Element> elements = new ArrayList<>();
		for (int i = 0; i < nodes.getLength(); i++)
			elements.add((Element) nodes.item(i));
		return elements;
	}
}
