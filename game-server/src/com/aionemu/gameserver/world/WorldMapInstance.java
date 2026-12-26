package com.aionemu.gameserver.world;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.configs.main.WorldConfig;
import com.aionemu.gameserver.instance.handlers.InstanceHandler;
import com.aionemu.gameserver.model.gameobjects.*;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.geometry.RectangleArea;
import com.aionemu.gameserver.model.team.GeneralTeam;
import com.aionemu.gameserver.model.templates.quest.QuestNpc;
import com.aionemu.gameserver.model.templates.world.WorldMapTemplate;
import com.aionemu.gameserver.model.templates.zone.ZoneClassName;
import com.aionemu.gameserver.network.aion.serverpackets.SM_QUEST_ACTION;
import com.aionemu.gameserver.questEngine.QuestEngine;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.utils.collections.CollectionUtil;
import com.aionemu.gameserver.world.exceptions.DuplicateAionObjectException;
import com.aionemu.gameserver.world.zone.ZoneAttributes;
import com.aionemu.gameserver.world.zone.ZoneInstance;

/**
 * World map instance object.
 * 
 * @author -Nemesiss-
 */
public abstract class WorldMapInstance implements Iterable<VisibleObject> {

	private static final Logger log = LoggerFactory.getLogger(WorldMapInstance.class);
	public static final int regionSize = WorldConfig.WORLD_REGION_SIZE;
	private static final AtomicInteger nextDynamicWorldId = new AtomicInteger(0x80000000);

	private final WorldMap parent;
	protected final Map<Integer, MapRegion> regions = new HashMap<>();
	private final Map<Integer, VisibleObject> worldMapObjects = new ConcurrentHashMap<>(); // All objects spawned in this world map instance
	private final Map<Integer, Npc> worldMapNpcs = new ConcurrentHashMap<>(); // All npcs spawned in this world map instance
	private final Map<Integer, Player> worldMapPlayers = new ConcurrentHashMap<>(); // All players spawned in this world map instance
	private final Set<Integer> registeredObjects = ConcurrentHashMap.newKeySet();
	private final Set<Integer> questIds = ConcurrentHashMap.newKeySet();
	private final InstanceHandler instanceHandler;
	private final int instanceId; // Id of this instance (channel)
	private final int dynamicWorldId;
	private final int maxPlayers;
	private WorldPosition startPos;
	private long lastPlayerLeaveTime;
	private GeneralTeam<?, ?> registeredTeam;
	private Future<?> emptyInstanceTask, updateNearbyQuestsTask;
	private long timeLimitEndMillis; // 0 while no time limit was started
	private SM_QUEST_ACTION.TimerStyle timeLimitStyle;

	public WorldMapInstance(WorldMap parent, int instanceId, int maxPlayers, Function<WorldMapInstance, InstanceHandler> instanceHandlerSupplier) {
		this.parent = parent;
		this.instanceHandler = instanceHandlerSupplier.apply(this);
		this.instanceId = instanceId;
		this.maxPlayers = maxPlayers;
		this.dynamicWorldId = parent.isInstanceType() && !isPersonalWorld(parent.getMapId()) ? nextDynamicWorldId.getAndIncrement() : 0;
		initMapRegions();
	}

	private static boolean isPersonalWorld(int mapId) {
		WorldMapType worldType = WorldMapType.getWorld(mapId);
		return worldType != null && worldType.isPersonal();
	}

	/**
	 * @return The world id the client knows this map instance by: a separate dynamic id for instanced maps, the map id plus the
	 *         channel for open worlds and the negated map id plus channel on personal maps.
	 */
	public int getClientWorldId() {
		if (dynamicWorldId != 0)
			return dynamicWorldId;
		int worldId = getMapId() + instanceId - 1;
		return isPersonalWorld(getMapId()) ? -worldId : worldId;
	}

	public int getMapId() {
		return getParent().getMapId();
	}

	public WorldMap getParent() {
		return parent;
	}

	public WorldMapTemplate getTemplate() {
		return parent.getTemplate();
	}

	/**
	 * @return MapRegion that contains the given coordinates.
	 */
	public abstract MapRegion getRegion(float x, float y, float z);

	protected final MapRegion createMapRegion(int regionId, Collection<ZoneInstance> allZones, RectangleArea area) {
		ZoneInstance[] zones = allZones.stream().filter(zone -> zone.getAreaTemplate().intersectsRectangle(area)).toArray(ZoneInstance[]::new);
		return new MapRegion(regionId, this, zones);
	}

	protected abstract void initMapRegions();

	public abstract boolean isPersonal();

	public abstract int getOwnerId();

	public void addObject(VisibleObject object) {
		if (worldMapObjects.putIfAbsent(object.getObjectId(), object) != null) {
			throw new DuplicateAionObjectException(object, worldMapObjects.get(object.getObjectId()));
		}
		if (object instanceof Npc) {
			worldMapNpcs.put(object.getObjectId(), (Npc) object);
			QuestNpc qNpc = QuestEngine.getInstance().getQuestNpc(object.getObjectTemplate().getTemplateId());
			if (qNpc != null) {
				boolean updateNearbyQuests = false;
				for (int id : qNpc.getOnQuestStart()) {
					if (questIds.add(id)) {
						updateNearbyQuests = true;
					}
				}
				if (updateNearbyQuests && updateNearbyQuestsTask == null) { // delayed with null check to prevent packet spam on multispawns (bases, siege,
																																		// ...)
					updateNearbyQuestsTask = ThreadPoolManager.getInstance().schedule(() -> {
						updateNearbyQuestsTask = null;
						forEachPlayer(player -> player.getController().updateNearbyQuests());
					}, 1500);
				}
			}
		}
		if (object instanceof Player player) {
			worldMapPlayers.put(object.getObjectId(), player);
		}
	}

	public void removeObject(AionObject object) {
		worldMapObjects.remove(object.getObjectId());
		if (object instanceof Player player) {
			lastPlayerLeaveTime = System.currentTimeMillis();
			if (player.isInFlyingState()) {
				// necessary for fly maps like the abyss (they don't have FlyZones, so no FlyZoneInstance.onLeave() is called)
				player.getController().onLeaveFlyArea();
			}
			worldMapPlayers.remove(object.getObjectId());
		} else if (object instanceof Npc) {
			worldMapNpcs.remove(object.getObjectId());
		}
	}

	public int getPlayerCount() {
		return worldMapPlayers.size();
	}

	public List<Player> getPlayersInside() {
		return new ArrayList<>(worldMapPlayers.values());
	}

	/**
	 * Gets the player with the given object id in this world map instance
	 * 
	 * @return Player or null if there is no player with this id on the map instance
	 */
	public Player getPlayer(int objId) {
		return worldMapPlayers.get(objId);
	}

	public VisibleObject getObject(int objId) {
		return worldMapObjects.get(objId);
	}

	public Npc getNpc(int npcId) {
		for (Npc npc : worldMapNpcs.values()) {
			if (npc != null && npc.getNpcId() == npcId)
				return npc;
		}
		return null;
	}

	public List<Npc> getNpcs(int... npcIds) {
		List<Npc> npcs = new ArrayList<>();
		forEachNpc(npc -> {
			for (int npcId : npcIds) {
				if (npc.getNpcId() == npcId)
					npcs.add(npc);
			}
		});
		return npcs;
	}

	public List<Npc> getNpcs() {
		List<Npc> npcs = new ArrayList<>();
		forEachNpc(npcs::add);
		return npcs;
	}

	public VisibleObject getObjectByStaticId(int staticId) {
		return worldMapObjects.values().stream().filter(o -> o != null && o.getSpawn() != null && o.getSpawn().getStaticId() == staticId).findAny().orElse(null);
	}

	public int getInstanceId() {
		return instanceId;
	}

	public void registerTeam(GeneralTeam<?, ?> team) {
		if (registeredTeam != null)
			throw new IllegalStateException("A team for instance " + instanceId + " of map " + getMapId() + " is already registered");
		registeredTeam = team;
		register(team.getTeamId());
	}

	public void register(int objectId) {
		registeredObjects.add(objectId);
	}

	public Set<Integer> getRegisteredObjects() {
		return registeredObjects;
	}

	/**
	 * @return Count of all registered objects with this instance. Since objects can be players or teams, it does not resemble registered player count.
	 */
	public int getRegisteredCount() {
		return registeredObjects.size();
	}

	public boolean isRegistered(int objectId) {
		return registeredObjects.contains(objectId);
	}

	public Future<?> getEmptyInstanceTask() {
		return emptyInstanceTask;
	}

	public void setEmptyInstanceTask(Future<?> emptyInstanceTask) {
		this.emptyInstanceTask = emptyInstanceTask;
	}

	public GeneralTeam<?, ?> getRegisteredTeam() {
		return registeredTeam;
	}

	public Set<Integer> getQuestIds() {
		return questIds;
	}

	public final InstanceHandler getInstanceHandler() {
		return instanceHandler;
	}

	public void setStartPos(WorldPosition startPos) {
		this.startPos = startPos;
	}

	public WorldPosition getStartPos() {
		return startPos;
	}

	public int getMaxPlayers() {
		return maxPlayers;
	}

	public boolean isFull() {
		return maxPlayers > 0 && getPlayerCount() >= maxPlayers;
	}

	public long getLastPlayerLeaveTime() {
		return lastPlayerLeaveTime;
	}

	/**
	 * Shows a time limit to everyone inside. Players who enter later see the time that is left, players who leave lose the timer.
	 */
	public void startTimeLimit(int seconds) {
		startTimeLimit(seconds, SM_QUEST_ACTION.TimerStyle.INSTANCE);
	}

	/**
	 * @param style
	 *          how the client draws the timer, see {@link SM_QUEST_ACTION.TimerStyle}
	 */
	public synchronized void startTimeLimit(int seconds, SM_QUEST_ACTION.TimerStyle style) {
		timeLimitStyle = style;
		timeLimitEndMillis = System.currentTimeMillis() + seconds * 1000L;
		forEachPlayer(player -> PacketSendUtility.sendPacket(player, SM_QUEST_ACTION.instanceTimer(instanceId, seconds, style)));
	}

	/**
	 * Removes the time limit for everyone inside, e.g. when they made it in time.
	 */
	public synchronized void stopTimeLimit() {
		if (timeLimitEndMillis == 0)
			return;
		timeLimitEndMillis = 0;
		forEachPlayer(player -> PacketSendUtility.sendPacket(player, SM_QUEST_ACTION.instanceTimer(instanceId, 0, timeLimitStyle)));
	}

	/**
	 * @return The seconds left until the time limit ends, 0 if there is none.
	 */
	public synchronized int getTimeLimitRemainingSeconds() {
		long end = timeLimitEndMillis;
		return end == 0 ? 0 : (int) Math.max(0, (end - System.currentTimeMillis()) / 1000);
	}

	/**
	 * Shows the time that is left to a player who entered.
	 */
	public synchronized void showTimeLimit(Player player) {
		int remainingSeconds = getTimeLimitRemainingSeconds();
		if (remainingSeconds > 0)
			PacketSendUtility.sendPacket(player, SM_QUEST_ACTION.instanceTimer(instanceId, remainingSeconds, timeLimitStyle));
	}

	/**
	 * Takes the timer away from a player who leaves.
	 */
	public synchronized void hideTimeLimit(Player player) {
		if (timeLimitEndMillis != 0)
			PacketSendUtility.sendPacket(player, SM_QUEST_ACTION.instanceTimer(instanceId, 0, timeLimitStyle));
	}

	public void setDoorState(int staticId, boolean open) {
		for (VisibleObject v : worldMapObjects.values()) {
			if (v instanceof StaticDoor staticDoor && v.getSpawn().getStaticId() == staticId) {
				staticDoor.setOpen(open);
				return;
			}
		}
		log.warn("Door (ID: {}) doesn't exist", staticId, new RuntimeException());
	}

	/**
	 * @return True if the given coordinates are inside a fly zone. Coordinate based counterpart of {@link Creature#isInsideFlyZone()} that does not
	 * depend on the periodic zone update.
	 */
	public boolean isInsideFlyZone(float x, float y, float z) {
		MapRegion region = getRegion(x, y, z);
		if (region != null && region.isInsideZone(ZoneClassName.NO_FLY, x, y, z))
			return false;
		return getTemplate().hasAttribute(ZoneAttributes.FLY) || region != null && region.isInsideZone(ZoneClassName.FLY, x, y, z);
	}

	public Iterator<VisibleObject> iterator() {
		return worldMapObjects.values().iterator();
	}

	public void forEachNpc(Consumer<Npc> consumer) {
		CollectionUtil.forEach(worldMapNpcs.values(), consumer);
	}

	public void forEachPlayer(Consumer<Player> consumer) {
		CollectionUtil.forEach(worldMapPlayers.values(), consumer);
	}

	public void forEachObject(Consumer<VisibleObject> consumer) {
		CollectionUtil.forEach(worldMapObjects.values(), consumer);
	}

	public void forEachDoor(Consumer<StaticDoor> consumer) {
		CollectionUtil.forEach(worldMapObjects.values(), o -> {
			if (o instanceof StaticDoor staticDoor)
				consumer.accept(staticDoor);
		});
	}

	@Override
	public String toString() {
		return "WorldMapInstance " + getMapId() + " [" + instanceId + "]";
	}
}
