package com.aionemu.gameserver.world;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.siege.SiegeNpc;
import com.aionemu.gameserver.model.siege.SiegeModType;
import com.aionemu.gameserver.model.templates.flypath.FlightPath;
import com.aionemu.gameserver.model.templates.zone.ZoneClassName;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.world.zone.ZoneInstance;

/**
 * Just some part of map.
 * 
 * @author -Nemesiss-
 */
public class MapRegion {

	private static final Comparator<ZoneInstance> zoneComparator = Comparator.comparing((ZoneInstance z) -> z.getZoneTemplate().getZoneType())
		.thenComparingInt(z -> z.getZoneTemplate().getPriority())
		.thenComparingInt(z -> z.getZoneTemplate().getName().hashCode());

	private final int regionId;
	private final WorldMapInstance parent;
	private MapRegion[] neighboursIncludingSelf = { this };
	private final ZoneInstance[] zonesSortedByTypeAndPriority;
	private final Set<VisibleObject> objects = ConcurrentHashMap.newKeySet();
	private int playerCount;
	private boolean regionActive = false;
	private ScheduledFuture<?> deactivationTask;

	MapRegion(int id, WorldMapInstance parent, ZoneInstance[] zones) {
		this.regionId = id;
		this.parent = parent;
		this.zonesSortedByTypeAndPriority = zones;
		Arrays.sort(zonesSortedByTypeAndPriority, zoneComparator);
	}

	public int getRegionId() {
		return regionId;
	}

	public WorldMapInstance getParent() {
		return parent;
	}

	public Set<VisibleObject> getObjects() {
		return objects;
	}

	public MapRegion[] getNeighbours() {
		return neighboursIncludingSelf;
	}

	void addNeighbourRegion(MapRegion neighbour) {
		neighboursIncludingSelf = Arrays.copyOf(neighboursIncludingSelf, neighboursIncludingSelf.length + 1);
		neighboursIncludingSelf[neighboursIncludingSelf.length - 1] = neighbour;
	}

	void add(VisibleObject object) {
		if (!objects.add(object))
			return;
		if (object instanceof Player) {
			if (incrementPlayerCount() == 1)
				activate();
		} else if (isActiveSiegeNpc(object) && setRegionState(true)) {
			ThreadPoolManager.getInstance().execute(() -> notifyCreatures(AIEventType.ACTIVATE));
		}
	}

	void remove(VisibleObject object) {
		if (!objects.remove(object))
			return;
		if (object instanceof Player) {
			if (decrementPlayerCount() == 0)
				scheduleDeactivation();
		} else if (isActiveSiegeNpc(object)) {
			scheduleDeactivation();
		}
	}

	private synchronized int incrementPlayerCount() {
		cancelDeactivation();
		return ++playerCount;
	}

	private synchronized int decrementPlayerCount() {
		return playerCount == 0 ? 0 : --playerCount;
	}

	private synchronized boolean setRegionState(boolean active) {
		if (regionActive == active)
			return false;
		regionActive = active;
		return true;
	}

	private void activate() {
		List<MapRegion> activatedRegions = new ArrayList<>();
		for (MapRegion mapRegion : neighboursIncludingSelf) {
			if (mapRegion.setRegionState(true))
				activatedRegions.add(mapRegion);
		}
		if (!activatedRegions.isEmpty())
			ThreadPoolManager.getInstance().execute(() -> activatedRegions.forEach(r -> r.notifyCreatures(AIEventType.ACTIVATE)));
	}

	private synchronized void cancelDeactivation() {
		if (deactivationTask != null) {
			deactivationTask.cancel(false);
			deactivationTask = null;
		}
	}

	private synchronized void scheduleDeactivation() {
		if (hasPlayersOrPendingDeactivation())
			return;
		if (parent.getParent().isInstanceType() || parent.getMapId() == WorldMapType.TRANSIDIUM_ANNEX.getId())
			return;
		ScheduledFuture<?>[] self = new ScheduledFuture<?>[1];
		self[0] = deactivationTask = ThreadPoolManager.getInstance().schedule(() -> {
			synchronized (this) {
				if (deactivationTask != self[0])
					return;
				deactivationTask = null;
			}
			for (MapRegion mapRegion : neighboursIncludingSelf)
				mapRegion.tryDeactivate();
		}, 60, TimeUnit.SECONDS);
	}

	private void tryDeactivate() {
		if (!isActive() || shouldStayActive())
			return;
		if (!setRegionState(false))
			return;
		if (shouldStayActive()) {
			if (setRegionState(true))
				notifyCreatures(AIEventType.ACTIVATE);
			return;
		}
		notifyCreatures(AIEventType.DEACTIVATE);
	}

	private boolean isActiveSiegeNpc(VisibleObject object) {
		return object instanceof SiegeNpc siegeNpc && siegeNpc.getSpawn().getSiegeModType() != SiegeModType.PEACE;
	}

	private boolean hasActiveSiegeNpc() {
		for (VisibleObject object : objects) {
			if (isActiveSiegeNpc(object))
				return true;
		}
		return false;
	}

	private void notifyCreatures(AIEventType event) {
		for (VisibleObject visObject : objects) {
			if (visObject instanceof Creature creature)
				creature.getAi().onGeneralEvent(event);
		}
	}

	public synchronized boolean isActive() {
		return regionActive;
	}

	private synchronized boolean hasPlayersOrPendingDeactivation() {
		return playerCount > 0 || deactivationTask != null;
	}

	private boolean shouldStayActive() {
		if (hasActiveSiegeNpc())
			return true;
		for (MapRegion r : neighboursIncludingSelf) {
			if (r.hasPlayersOrPendingDeactivation())
				return true;
		}
		return false;
	}

	public void revalidateZones(Creature creature) {
		// the position along a flight transporter's path isn't validated, so zones are only left until the player lands
		boolean onFlightTransporter = creature instanceof Player player && player.isUsingFlightPath(FlightPath.Type.FLIGHT_TRANSPORTER);
		ZoneClassName zoneType = null;
		boolean enteredPriorityZone = false;
		for (ZoneInstance zone : zonesSortedByTypeAndPriority) {
			if (zone.isIgnored(creature))
				continue;
			if (zoneType != zone.getZoneTemplate().getZoneType()) {
				zoneType = zone.getZoneTemplate().getZoneType();
				enteredPriorityZone = false;
			}
			if (!creature.isSpawned() || enteredPriorityZone || onFlightTransporter || !zone.revalidate(creature)) {
				zone.onLeave(creature);
				continue;
			}
			if (zone.getZoneTemplate().getPriority() != 0) {
				enteredPriorityZone = true;
			}
			zone.onEnter(creature);
		}
	}

	public List<ZoneInstance> findZones(Creature creature) {
		List<ZoneInstance> z = new ArrayList<>();
		for (ZoneInstance zone : zonesSortedByTypeAndPriority) {
			if (zone.isInsideCreature(creature)) {
				z.add(zone);
			}
		}
		return z;
	}

	/**
	 * @return The zone of the given type at the given position, null when there is none.
	 */
	public ZoneInstance findZone(ZoneClassName zoneType, float x, float y, float z) {
		return findZone(zone -> zone.getZoneTemplate().getZoneType() == zoneType, x, y, z);
	}

	private ZoneInstance findZone(Predicate<ZoneInstance> filter, float x, float y, float z) {
		for (ZoneInstance zone : zonesSortedByTypeAndPriority) {
			if (filter.test(zone) && zone.isInsideCoordinate(x, y, z))
				return zone;
		}
		return null;
	}

	private ZoneInstance findZone(Predicate<ZoneInstance> filter, Creature creature) {
		for (ZoneInstance zone : zonesSortedByTypeAndPriority) {
			if (filter.test(zone) && zone.isInsideCreature(creature))
				return zone;
		}
		return null;
	}

	public boolean onDie(Creature attacker, Creature target) {
		for (ZoneInstance zone : zonesSortedByTypeAndPriority) {
			if (zone.isInsideCreature(target)) {
				if (zone.onDie(attacker, target))
					return true;
			}
		}
		return false;
	}

	public boolean isInsideZone(String zoneName, float x, float y, float z) {
		return findZone(zone -> zone.matches(zoneName), x, y, z) != null;
	}

	public boolean isInsideZone(ZoneClassName zoneType, float x, float y, float z) {
		return findZone(zoneType, x, y, z) != null;
	}

	public boolean isInsideZone(String zoneName, Creature creature) {
		return findZone(zone -> zone.matches(zoneName), creature) != null;
	}

	/**
	 * Item use zones always have the same names instances, while we have unique names; Thus, a special check for item use.
	 */
	public boolean isInsideItemUseZone(String zoneName, Creature creature) {
		boolean checkFortresses = "_ABYSS_CASTLE_AREA_".equals(zoneName); // some items have this special zonename in uselimits
		return findZone(zone -> checkFortresses ? zone.getZoneTemplate().getZoneType() == ZoneClassName.FORT : zone.getZoneTemplate().getName().startsWith(zoneName), creature) != null;
	}

	public int getZoneCount() {
		return zonesSortedByTypeAndPriority.length;
	}
}
