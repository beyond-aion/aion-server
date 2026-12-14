package com.aionemu.gameserver.services;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.geoEngine.bounding.BoundingBox;
import com.aionemu.gameserver.geoEngine.scene.Geometry;
import com.aionemu.gameserver.geoEngine.scene.ShieldNode;
import com.aionemu.gameserver.model.geometry.RectangleArea;
import com.aionemu.gameserver.model.siege.SiegeLocation;
import com.aionemu.gameserver.model.siege.SiegeType;

/**
 * @author xavier, Rolandas, SVDNESS
 */
public class ShieldService {

	private static final Logger log = LoggerFactory.getLogger(ShieldService.class);
	private final Map<Integer, Set<ShieldNode>> registeredShields = new ConcurrentHashMap<>();

	private ShieldService() {
	}

	public void logDetachedShields() {
		registeredShields.forEach((mapId, shields) -> {
			if (!shields.isEmpty())
				log.warn("{} geo shield(s) are not attached to a SiegeLocation on map {}: {}", shields.size(), mapId, shields);
		});
	}

	/**
	 * Registers a geo shield, so it can be attached to its siege location.
	 */
	public void registerShield(int worldId, ShieldNode shieldNode) {
		registeredShields.computeIfAbsent(worldId, _ -> new HashSet<>()).add(shieldNode);
	}

	/**
	 * @return The siege location the geo shield belongs to or null.
	 */
	public SiegeLocation findSiegeLocation(Geometry geometry) {
		if (geometry.getParent() instanceof ShieldNode shieldNode && shieldNode.getSiegeLocationId() != 0)
			return SiegeService.getInstance().getSiegeLocation(shieldNode.getSiegeLocationId());
		return null;
	}

	/**
	 * Attaches geo shield and removes obsolete sphere shield if such exists. Should be called when geo shields and SiegeZoneInstance were created.
	 */
	public void attachShield(SiegeLocation location) {
		var mapId = location.getTemplate().getWorldId();
		var mapShields = registeredShields.get(mapId);
		if (mapShields == null) {
			return;
		}
		boolean attached = false;
		for (var it = mapShields.iterator(); it.hasNext(); ) {
			ShieldNode shieldNode = it.next();
			if (isShieldInsideLocation(shieldNode, location)) {
				it.remove();
				shieldNode.setSiegeLocationId(location.getLocationId());
				attached = true;
			}
		}
		if (!attached && location.getType() != SiegeType.OUTPOST && location.getLocationId() != 1241) // Outposts and Miren don't have shields
			log.warn("Could not find a shield for location ID {}", location.getLocationId());
		else if (attached && location.getTemplate().getShieldSkillId() == 0)
			log.warn("Location ID {} has a shield but no shield skill", location.getLocationId());
	}

	private boolean isShieldInsideLocation(ShieldNode shieldNode, SiegeLocation location) {
		var wb = shieldNode.getWorldBound();
		if (location.isInsideLocation(wb.getCenterX(), wb.getCenterY(), wb.getCenterZ()))
			return true;
		if (wb instanceof BoundingBox bb) {
			var min = bb.getMin(null);
			var max = bb.getMax(null);
			if (shieldNode.getChild(0).getName().equals("PR_A_AIRBUNKER_EFFECT_01A_CHILD1_324011"))
				min.z -= 6;
			RectangleArea rectangleArea = new RectangleArea(min.x, min.y, max.x, max.y, min.z, max.z);
			if (location.getZone().stream().anyMatch(z -> z.getAreaTemplate().intersectsRectangle(rectangleArea))) {
				return true;
			}
		}
		return false;
	}

	private static class SingletonHolder {

		protected static final ShieldService instance = new ShieldService();
	}

	public static ShieldService getInstance() {
		return SingletonHolder.instance;
	}
}
