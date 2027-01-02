package com.aionemu.gameserver.dataholders;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import jakarta.xml.bind.Unmarshaller;
import jakarta.xml.bind.annotation.*;

import com.aionemu.gameserver.model.templates.walker.WalkerMap;
import com.aionemu.gameserver.model.templates.walker.WalkerRoute;

/**
 * @author KKnD, Rolandas
 */
@XmlRootElement(name = "npc_walker")
@XmlAccessorType(XmlAccessType.FIELD)
public class WalkerData {

	@XmlElement(name = "walker_map")
	private List<WalkerMap> walkerMaps;

	@XmlTransient
	private final Map<Integer, Map<String, WalkerRoute>> walkerlistData = new HashMap<>();

	void afterUnmarshal(Unmarshaller u, Object parent) {
		for (WalkerMap walkerMap : walkerMaps) {
			Map<String, WalkerRoute> mapRoutes = walkerlistData.computeIfAbsent(walkerMap.getMapId(), _ -> new HashMap<>());
			for (WalkerRoute route : walkerMap.getRoutes()) {
				String key = route.getRouteId().toLowerCase(Locale.ROOT);
				if (mapRoutes.putIfAbsent(key, route) != null)
					throw new IllegalArgumentException("Duplicate route ID " + route.getRouteId() + " for map " + walkerMap.getMapId());
			}
		}
		walkerMaps = null;
	}

	public int size() {
		return walkerlistData.values().stream().mapToInt(Map::size).sum();
	}

	public WalkerRoute getWalkerRoute(int mapId, String routeId) {
		if (routeId == null)
			return null;
		Map<String, WalkerRoute> mapRoutes = walkerlistData.get(mapId);
		return mapRoutes != null ? mapRoutes.get(routeId.toLowerCase(Locale.ROOT)) : null;
	}
}
