package com.aionemu.gameserver.services.teleport;

import java.util.Comparator;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.configs.main.GeoDataConfig;
import com.aionemu.gameserver.configs.main.GeoDataConfig.Mode;
import com.aionemu.gameserver.controllers.movement.MovementMask;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.dataholders.PlayerInitialData;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.model.CreatureType;
import com.aionemu.gameserver.model.EmotionType;
import com.aionemu.gameserver.model.Race;
import com.aionemu.gameserver.model.TaskId;
import com.aionemu.gameserver.model.actions.PlayerMode;
import com.aionemu.gameserver.model.animations.ArrivalAnimation;
import com.aionemu.gameserver.model.animations.TeleportAnimation;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.Pet;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.BindPointPosition;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.player.RequestResponseHandler;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.model.items.storage.Storage;
import com.aionemu.gameserver.model.siege.SiegeLocation;
import com.aionemu.gameserver.model.templates.hotspot.HotspotTemplate;
import com.aionemu.gameserver.model.templates.npc.NpcTemplate;
import com.aionemu.gameserver.model.templates.portal.InstanceExit;
import com.aionemu.gameserver.model.templates.portal.PortalLoc;
import com.aionemu.gameserver.model.templates.portal.PortalPath;
import com.aionemu.gameserver.model.templates.portal.PortalScroll;
import com.aionemu.gameserver.model.templates.spawns.SpawnSearchResult;
import com.aionemu.gameserver.model.templates.spawns.SpawnSpotTemplate;
import com.aionemu.gameserver.model.templates.teleport.TelelocationTemplate;
import com.aionemu.gameserver.model.templates.teleport.TeleportLocation;
import com.aionemu.gameserver.model.templates.teleport.TeleportType;
import com.aionemu.gameserver.model.templates.teleport.TeleporterTemplate;
import com.aionemu.gameserver.network.aion.serverpackets.*;
import com.aionemu.gameserver.services.*;
import com.aionemu.gameserver.services.RecallService.CancelReason;
import com.aionemu.gameserver.services.conquerorAndProtectorSystem.ConquerorAndProtectorService;
import com.aionemu.gameserver.services.instance.InstanceService;
import com.aionemu.gameserver.services.item.ItemPacketService.ItemUpdateType;
import com.aionemu.gameserver.services.player.PlayerReviveService;
import com.aionemu.gameserver.services.trade.PricesService;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.utils.audit.AuditLogger;
import com.aionemu.gameserver.world.*;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * @author xTz, Neon
 */
public class TeleportService {

	private static final Logger log = LoggerFactory.getLogger(TeleportService.class);
	private static final long MIN_ANIMATION_MILLIS = 1_800;
	private static final long CONFIRMATION_TIMEOUT_MILLIS = 4_000;
	private static double[] eventPosAsmodians;
	private static double[] eventPosElyos;

	public static void teleportToFirstTeleportLocation(Player player, Npc teleporter, TeleportAnimation animation) {
		TeleporterTemplate teleporterTemplate = validateTeleporterAndGetTemplate(player, teleporter);
		if (teleporterTemplate == null)
			return;
		teleport(player, teleporterTemplate.getTeleLocIdData().getTelelocations().getFirst(), animation);
	}

	public static void teleport(Player player, TeleportLocation location, TeleportAnimation animation) {
		TelelocationTemplate locationTemplate = DataManager.TELELOCATION_DATA.getTelelocationTemplate(location.getLocId());
		if (locationTemplate == null) {
			log.warn("Missing teleloc_template in teleport_location.xml with locId {}", location.getLocId());
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_CANNOT_MOVE_TO_AIRPORT_NO_ROUTE());
			return;
		}

		int id = SiegeService.getInstance().getSiegeIdByLocId(location.getLocId());
		SiegeLocation fortress = id > 0 ? SiegeService.getInstance().getSiegeLocation(id) : null;
		if (fortress != null && !fortress.isCanTeleport(player)) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_CANNOT_MOVE_TO_AIRPORT_NO_ROUTE());
			return;
		}
		if (location.getRequiredQuest() != 0 && !player.isCompleteQuest(location.getRequiredQuest())) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_CANNOT_MOVE_TO_AIRPORT_NEED_FINISH_QUEST());
			return;
		}

		// the landing is checked against the end of the path
		if (location.getType() == TeleportType.FLIGHT && DataManager.FLY_PATH.getPathTemplate(location.getTeleportId() / 1000) == null) {
			log.warn("Missing flypath_location in flypath_template.xml for teleport id {}", location.getTeleportId());
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_CANNOT_MOVE_TO_AIRPORT_NO_ROUTE());
			return;
		}

		if (!checkKinahForTransportation(location, player, fortress != null && fortress.isVulnerable()))
			return;

		if (location.getType().equals(TeleportType.FLIGHT)) {
			abortPlayerActions(player);
			player.setState(CreatureState.FLYING);
			player.unsetState(CreatureState.ACTIVE);
			player.setFlightTeleportId(location.getTeleportId());
			PacketSendUtility.broadcastPacket(player, new SM_EMOTION(player, EmotionType.START_FLYTELEPORT, location.getTeleportId(), 0), true);
		} else {
			int instanceId = 1;
			int mapId = locationTemplate.getMapId();
			if (player.getWorldId() == mapId) {
				instanceId = player.getInstanceId();
			}
			sendLoc(player, mapId, instanceId, locationTemplate.getX(), locationTemplate.getY(), locationTemplate.getZ(),
				(byte) locationTemplate.getHeading(), animation);
		}
	}

	public static TeleporterTemplate validateTeleporterAndGetTemplate(Player player, Npc teleporter) {
		TeleporterTemplate template = DataManager.TELEPORTER_DATA.getTeleporterTemplateByNpcId(teleporter.getNpcId());
		if (template == null) {
			AuditLogger.log(player, "tried to use invalid teleporter " + teleporter + " (no teleporter data) at " + player.getPosition());
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_CANNOT_MOVE_TO_AIRPORT_WRONG_NPC());
			return null;
		}
		CreatureType creatureType = teleporter.getType(player);
		if (creatureType != CreatureType.FRIEND && creatureType != CreatureType.SUPPORT) {
			AuditLogger.log(player, "tried to use invalid teleporter " + teleporter + " (wrong race) at " + player.getPosition());
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_CANNOT_MOVE_TO_AIRPORT_WRONG_NPC());
			return null;
		}
		if (!PositionUtil.isInTalkRange(player, teleporter)) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_CANNOT_MOVE_TO_AIRPORT_FAR_FROM_NPC());
			return null;
		}
		if (player.isInFlyingState()) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_CANNOT_USE_AIRPORT_WHEN_FLYING());
			return null;
		}
		return template;
	}

	private static boolean checkKinahForTransportation(TeleportLocation location, Player player, boolean fortressVulnerable) {
		Storage inventory = player.getInventory();

		long transportationPrice;

		// If HiPassEffect is active, then all flight/teleport prices are 1 kinah
		if (player.getEffectController().hasAbnormalEffect(Effect::isHiPass))
			transportationPrice = 1;
		else {
			int basePrice = fortressVulnerable ? location.getPricePvp() : location.getPrice();
			transportationPrice = PricesService.getPriceForService(basePrice, player.getRace());
		}

		if (!inventory.tryDecreaseKinah(transportationPrice, ItemUpdateType.DEC_KINAH_FLY)) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_MSG_NOT_ENOUGH_KINA(transportationPrice));
			return false;
		}
		return true;
	}

	private static void sendLoc(Player player, int worldId, int instanceId, float x, float y, float z, byte h, TeleportAnimation animation) {
		sendLoc(player, worldId, instanceId, x, y, z, h, animation, null);
	}

	private static void sendLoc(Player player, int worldId, int instanceId, float x, float y, float z, byte h,
		TeleportAnimation animation, Runnable onArrive) {
		// a new teleport supersedes a pending one, including an instant move during another teleport's animation
		player.getController().cancelTask(TaskId.TELEPORT);
		player.unblockQuitting();
		SpawnTask spawnTask = new SpawnTask(player, worldId, instanceId, x, y, z, h, animation, onArrive);
		if (animation == TeleportAnimation.NONE) // instant teleport (don't wait for player fade-out)
			spawnTask.run();
		else {
			// the player stays in the world until the client confirms the animation; dying in the meantime cancels the teleport
			PacketSendUtility.sendPacket(player, new SM_TELEPORT_LOC(worldId, instanceId, x, y, z, h, animation));
			// task will be triggered from CM_TELEPORT_ANIMATION_DONE
			// stricter than retail: prevents a client to keep the teleport in reserve and use it later, for example to leave a fight.
			scheduleTeleport(spawnTask, CONFIRMATION_TIMEOUT_MILLIS);
		}
	}

	/**
	 * Moves the player 600 ms after a completed hotspot cast. Unlike retail, which moves even a player who died in the meantime, death cancels the
	 * move. The fee and the cooldown stay spent, as on retail.
	 */
	static void scheduleHotspotTeleport(Player player, HotspotTemplate hotspot) {
		player.unblockQuitting();
		scheduleTeleport(new SpawnTask(player, hotspot.getWorldId(), player.getInstanceId(), hotspot.getX(), hotspot.getY(), hotspot.getZ(),
			hotspot.getHeading(), TeleportAnimation.NONE, null), 600);
	}

	private static void scheduleTeleport(SpawnTask spawnTask, long delayMillis) {
		Player player = spawnTask.player();
		PendingTeleport teleportTask = new PendingTeleport(spawnTask);
		player.getController().addTask(TaskId.TELEPORT, teleportTask);
		ThreadPoolManager.getInstance().schedule(teleportTask::complete, delayMillis);
	}

	private static void abortPlayerActions(Player player) {
		player.getHotspot().cancel();
		player.getHotspot().clearBlock();
		if (DuelService.getInstance().isDueling(player))
			DuelService.getInstance().loseDuel(player);
		if (player.hasStore())
			PrivateStoreService.closePrivateStore(player);
		RecallService.getInstance().cancel(player, CancelReason.CANCELLED);
		player.getController().cancelCurrentSkill(null);
		player.setTarget(null);
		player.unsetPlayerMode(PlayerMode.RIDE);
		if (player.isUsingFlightTransporterOrWindstream())
			player.getFlyController().endFly(false);
	}

	private static void spawnOnSameMap(Player player) {
		PacketSendUtility.sendPacket(player, new SM_CHANNEL_INFO(player));
		PacketSendUtility.sendPacket(player, new SM_PLAYER_INFO(player));
		PacketSendUtility.sendPacket(player, new SM_STATS_INFO(player));
		PacketSendUtility.sendPacket(player, SM_MOTION.playerMotions(player));
		player.getController().startProtectionActiveTask(); // before spawning, so others never see the player unprotected
		World.getInstance().spawn(player);
		World.getInstance().spawn(player.getPet());
		player.getEffectController().updatePlayerEffectIcons(null);
		player.getController().updateZone();
		player.setPortAnimation(ArrivalAnimation.NONE);
	}

	private static void sendWorldChange(Player player) {
		PacketSendUtility.sendPacket(player, new SM_CHANNEL_INFO(player));
		PacketSendUtility.sendPacket(player, new SM_PLAYER_SPAWN(player));
		dismissPetOnArrival(player);
	}

	private static void movePetIfAllowed(Player player, int worldId, int instanceId, float x, float y, float z, byte heading) {
		if (worldId != WorldMapType.LIVE_PARTY_CONCERT_HALL.getId())
			World.getInstance().setPosition(player.getPet(), worldId, instanceId, x, y, z, heading);
	}

	private static void dismissPetOnArrival(Player player) {
		if (player.getWorldId() != WorldMapType.LIVE_PARTY_CONCERT_HALL.getId())
			return;

		Pet pet = player.getPet();
		if (pet != null && pet.getController().delete()) {
			// The owner has already despawned and won't receive the visibility callback's packet.
			PacketSendUtility.sendPacket(player, SM_PET.dismissed(pet.getObjectId()));
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_MSG_PET_CANT_SUMMON_HERE());
		}
	}

	public static void teleportTo(Player player, WorldPosition pos) {
		if (player.getWorldId() == pos.getMapId()) {
			// instant move; a pending animated teleport must not fire its old destination afterwards
			player.getController().cancelTask(TaskId.TELEPORT);
			abortPlayerActions(player);
			World.getInstance().setPosition(player, pos.getMapId(), pos.getInstanceId(), pos.getX(), pos.getY(), pos.getZ(), pos.getHeading());
			movePetIfAllowed(player, pos.getMapId(), pos.getInstanceId(), pos.getX(), pos.getY(), pos.getZ(), pos.getHeading());
			spawnOnSameMap(player);
		} else if (player.isDead()) {
			teleportDeadTo(player, pos.getMapId(), pos.getInstanceId(), pos.getX(), pos.getY(), pos.getZ(), pos.getHeading());
		} else {
			teleportTo(player, pos.getMapId(), pos.getInstanceId(), pos.getX(), pos.getY(), pos.getZ(), pos.getHeading(), TeleportAnimation.NONE);
		}
	}

	public static void teleportDeadTo(Player player, int worldId, int instanceId, float x, float y, float z, byte heading) {
		if (player.getWorldId() != worldId || player.getInstanceId() != instanceId) {
			ConquerorAndProtectorService.getInstance().onLeaveMap(player);
			InstanceService.onLeaveInstance(player);
		}
		World.getInstance().setPosition(player, worldId, instanceId, x, y, z, heading);
		movePetIfAllowed(player, worldId, instanceId, x, y, z, heading);
		sendWorldChange(player);
		player.setPortAnimation(ArrivalAnimation.LANDING);
		PacketSendUtility.sendPacket(player, new SM_PLAYER_INFO(player));

		if (player.isLegionMember() && player.getLegionMember().getWorldId() != worldId)
			LegionService.getInstance().updateMemberInfo(player);
	}

	public static void teleportTo(Player player, int worldId, float x, float y, float z) {
		teleportTo(player, worldId, x, y, z, player.getHeading(), TeleportAnimation.NONE);
	}

	public static void teleportTo(Player player, int worldId, float x, float y, float z, byte h) {
		teleportTo(player, worldId, x, y, z, h, TeleportAnimation.NONE);
	}

	public static void teleportTo(Player player, int worldId, float x, float y, float z, byte h, TeleportAnimation animation) {
		teleportTo(player, worldId, player.getWorldId() != worldId ? 1 : player.getInstanceId(), x, y, z, h, animation);
	}

	public static void teleportTo(Player player, int worldId, int instanceId, float x, float y, float z) {
		teleportTo(player, worldId, instanceId, x, y, z, player.getHeading(), TeleportAnimation.NONE);
	}

	public static void teleportTo(Player player, int worldId, int instanceId, float x, float y, float z, byte h) {
		teleportTo(player, worldId, instanceId, x, y, z, h, TeleportAnimation.NONE);
	}

	public static void teleportTo(Player player, WorldMapInstance instance, float x, float y, float z) {
		teleportTo(player, instance.getMapId(), instance.getInstanceId(), x, y, z, player.getHeading(), TeleportAnimation.NONE);
	}

	public static void teleportTo(Player player, WorldMapInstance instance, float x, float y, float z, byte h) {
		teleportTo(player, instance.getMapId(), instance.getInstanceId(), x, y, z, h, TeleportAnimation.NONE);
	}

	public static void teleportTo(Player player, WorldMapInstance instance, float x, float y, float z, byte h, TeleportAnimation animation) {
		teleportTo(player, instance.getMapId(), instance.getInstanceId(), x, y, z, h, animation);
	}

	public static void teleportTo(final Player player, final int worldId, final int instanceId, final float x, final float y, final float z,
		final byte heading, TeleportAnimation animation) {
		if (player.isDead())
			PlayerReviveService.revive(player, 20, 20, true, 0);
		sendLoc(player, worldId, instanceId, x, y, z, heading, animation);
	}

	public static void showMap(Player player, Npc npc) {
		TeleporterTemplate template = validateTeleporterAndGetTemplate(player, npc);
		if (template != null)
			PacketSendUtility.sendPacket(player, new SM_TELEPORT_MAP(npc.getObjectId(), template.getTeleportId()));
	}

	public static void teleportToPrison(Player player) {
		if (player.getRace() == Race.ELYOS)
			teleportTo(player, WorldMapType.LF_PRISON.getId(), 275, 239, 49);
		else if (player.getRace() == Race.ASMODIANS)
			teleportTo(player, WorldMapType.DF_PRISON.getId(), 275, 239, 49);
	}

	/**
	 * Teleports the player to the nearest living npc with the given ID on his map. If there's none, he's teleported to its nearest spawn spot, or to
	 * another map where it spawns.
	 * <p>
	 * Differs from retail, which teleports exactly onto the first created npc with that ID, no matter on which map it is.
	 */
	public static void teleportToNpc(Player player, int npcId) {
		WorldMapInstance instance = player.getPosition().getWorldMapInstance();
		Npc npc = findNearestLivingNpc(instance, npcId, player.getX(), player.getY(), player.getZ());
		if (npc != null) {
			teleportInFrontOf(player, instance, npcId, npc.getX(), npc.getY(), npc.getZ(), npc.getHeading());
			return;
		}

		SpawnSearchResult searchResult = DataManager.SPAWNS_DATA.getNearestSpawnByNpcId(player, npcId, player.getWorldId());
		if (searchResult == null) {
			log.warn("No npc spawn found for : {}", npcId);
			return;
		}

		SpawnSpotTemplate spot = searchResult.getSpot();
		if (player.getWorldId() != searchResult.getWorldId()) {
			if (World.getInstance().getWorldMap(searchResult.getWorldId()).isInstanceType())
				instance = InstanceService.getOrRegisterInstance(searchResult.getWorldId(), player);
			else
				instance = World.getInstance().getWorldMap(searchResult.getWorldId()).getMainWorldMapInstance();
			npc = findNearestLivingNpc(instance, npcId, spot.getX(), spot.getY(), spot.getZ());
			if (npc != null) {
				teleportInFrontOf(player, instance, npcId, npc.getX(), npc.getY(), npc.getZ(), npc.getHeading());
				return;
			}
		}
		teleportInFrontOf(player, instance, npcId, spot.getX(), spot.getY(), spot.getZ(), spot.getHeading());
	}

	private static Npc findNearestLivingNpc(WorldMapInstance instance, int npcId, float x, float y, float z) {
		return instance.getNpcs(npcId).stream()
			.filter(npc -> npc.isSpawned() && !npc.isDead())
			.min(Comparator.comparingDouble(npc -> PositionUtil.getDistance(npc, x, y, z)))
			.orElse(null);
	}

	/**
	 * Teleports the player 1m in front of the npc, or next to it if something is in the way.
	 */
	private static void teleportInFrontOf(Player player, WorldMapInstance instance, int npcId, float x, float y, float z, byte npcHeading) {
		NpcTemplate npcTemplate = DataManager.NPC_DATA.getNpcTemplate(npcId);
		float npcRadius = npcTemplate == null ? 1 : npcTemplate.getBoundRadius().getFront(); // StaticObject has no npcTemplate since it's no npc
		float distance = 1 + npcRadius;
		Vector3f pos = GeoService.getInstance().findPlaceNextToObject(instance.getMapId(), instance.getInstanceId(), x, y, z,
			PositionUtil.convertHeadingToAngle(npcHeading), distance, distance + 2);
		byte heading = PositionUtil.getHeadingTowards(pos.getX(), pos.getY(), x, y);
		teleportTo(player, instance, pos.getX(), pos.getY(), pos.getZ(), heading, TeleportAnimation.NONE);
	}

	/**
	 * This method will send the set bind point packet
	 */
	public static void sendObeliskBindPoint(Player player) {
		int worldId;
		float x, y, z;
		if (player.getBindPoint() != null) {
			BindPointPosition bplist = player.getBindPoint();
			worldId = bplist.getMapId();
			x = bplist.getX();
			y = bplist.getY();
			z = bplist.getZ();
		} else {
			PlayerInitialData.LocationData locationData = DataManager.PLAYER_INITIAL_DATA.getSpawnLocation(player.getRace());
			worldId = locationData.getMapId();
			x = locationData.getX();
			y = locationData.getY();
			z = locationData.getZ();
		}
		PacketSendUtility.sendPacket(player, new SM_BIND_POINT_INFO(worldId, x, y, z));
	}

	public static void sendKiskBindPoint(Player player) {
		if (player.getKisk() != null)
			PacketSendUtility.sendPacket(player, new SM_BIND_POINT_INFO(player.getKisk()));
	}

	public static void moveToBindLocation(Player player) {
		float x, y, z;
		int worldId;
		byte h;

		if (player.getBindPoint() != null) {
			BindPointPosition bplist = player.getBindPoint();
			worldId = bplist.getMapId();
			x = bplist.getX();
			y = bplist.getY();
			z = bplist.getZ();
			h = bplist.getHeading();
		} else {
			PlayerInitialData.LocationData locationData = DataManager.PLAYER_INITIAL_DATA.getSpawnLocation(player.getRace());
			worldId = locationData.getMapId();
			x = locationData.getX();
			y = locationData.getY();
			z = locationData.getZ();
			h = locationData.getHeading();
		}
		teleportTo(player, worldId, x, y, z, h);
	}

	public static void moveToTargetWithDistance(VisibleObject object, Player player, int direction, int distance) {
		double radian = Math.toRadians(PositionUtil.convertHeadingToAngle(object.getHeading()));
		float x0 = object.getX();
		float y0 = object.getY();
		float x1 = (float) (Math.cos(Math.PI * direction + radian) * distance);
		float y1 = (float) (Math.sin(Math.PI * direction + radian) * distance);
		teleportTo(player, object.getWorldId(), x0 + x1, y0 + y1, object.getZ());
	}

	public static void moveToInstanceExit(Player player, int worldId, Race race) {
		InstanceExit instanceExit = DataManager.INSTANCE_EXIT_DATA.getInstanceExit(worldId, race);
		if (instanceExit != null && InstanceService.instanceExists(instanceExit.getExitWorld(), 1)) {
			teleportTo(player, instanceExit.getExitWorld(), instanceExit.getX(), instanceExit.getY(), instanceExit.getZ(), instanceExit.getH());
		} else {
			if (instanceExit == null)
				log.warn("No instance exit found for race: {} {}", race, worldId);
			moveToBindLocation(player);
		}
	}

	public static void useTeleportScroll(Player player, String portalName, int worldId) {
		PortalScroll template = DataManager.PORTAL2_DATA.getPortalScroll(portalName);
		if (template == null) {
			log.warn("No portal template found for: {} {}", portalName, worldId);
			return;
		}

		Race playerRace = player.getRace();
		PortalPath portalPath = template.getPortalPath();
		if (portalPath == null) {
			log.warn("No portal scroll for {} on: {} {}", playerRace, portalName, worldId);
			return;
		}
		PortalLoc loc = DataManager.PORTAL_LOC_DATA.getPortalLoc(portalPath.getLocId());
		if (loc == null) {
			log.warn("No portal loc for locId {}", portalPath.getLocId());
			return;
		}
		teleportTo(player, worldId, loc.getX(), loc.getY(), loc.getZ());
	}

	public static void changeChannel(Player player, int channel) {
		WorldMap map = player.getWorldMapInstance().getParent();
		// Channels exist only in open worlds; on instance maps the number would select another group's instance.
		if (map.isInstanceType() || channel < 0 || map.getWorldMapInstance(channel + 1) == null) {
			AuditLogger.log(player, "tried to change to invalid channel " + channel + " of map " + player.getWorldId() + " at " + player.getPosition());
			return;
		}
		if (!canChangeChannelNow(player, map)) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_CANT_CHANGE_CHANNEL_NOW());
			return;
		}
		// the cooldown counts from the end of any teleport, including the previous channel change
		int cooldownSeconds = map.getTemplate().getChannelChangeCooldownSeconds();
		int remainingSeconds = (int) (cooldownSeconds - player.getMillisSinceSpawn() / 1000);
		if (remainingSeconds > 0) {
			PacketSendUtility.sendPacket(player,
				SM_SYSTEM_MESSAGE.STR_MSG_REMAIN_CHANGE_CHANNEL_COOLTIME(Integer.toString(cooldownSeconds), Integer.toString(remainingSeconds)));
			return;
		}
		// retail sends the teleport request with the beam and only after the animation the channel message and the new world
		sendLoc(player, player.getWorldId(), channel + 1, player.getX(), player.getY(), player.getZ(), player.getHeading(),
			TeleportAnimation.FADE_OUT_BEAM,
			() -> PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_MSG_TELEPORT_ZONECHANNEL(channel + 1)));
	}

	private static boolean canChangeChannelNow(Player player, WorldMap map) {
		if (map.getInstanceCount() <= 1)
			return false;
		// retail does not check combat, but then a forged packet would let players escape a fight
		if (player.getController().isInCombat())
			return false;
		return canRelocateOnMap(player);
	}

	static boolean canRelocateOnMap(Player player) {
		if (player.isDead() || !player.isSpawned() || player.hasStore() || player.isTrading() || player.isLooting())
			return false;
		if (player.isFlying() || player.isUsingFlightTransporterOrWindstream() || player.isInPlayerMode(PlayerMode.RIDE))
			return false;
		if (player.isInState(CreatureState.RESTING) || player.isInState(CreatureState.CHAIR))
			return false;
		if ((player.getMoveController().getMovementMask() & MovementMask.VEHICLE) != 0 || player.getController().hasTask(TaskId.TELEPORT))
			return false;
		if (player.getInteractionTask() != null) // gathering or crafting
			return false;
		return GeoDataConfig.MODE != Mode.ON || !Float.isNaN(GeoService.getInstance().getZ(player, player.getZ() + 0.3f, player.getZ() - 0.3f));
	}

	public static void setEventPos(WorldPosition pos, Race race) {
		if (race == Race.ELYOS) {
			eventPosElyos = new double[] { pos.getMapId(), pos.getInstanceId(), pos.getX(), pos.getY(), pos.getZ(), pos.getHeading() };
			log.info("elyos: mapId: {}, instanceId: {}, X: {}, Y: {}, Z: {}, H: {}", pos.getMapId(), (int) eventPosElyos[1], eventPosElyos[2],
				eventPosElyos[3], eventPosElyos[4], (byte) eventPosElyos[5]);
		} else if (race == Race.ASMODIANS) {
			eventPosAsmodians = new double[] { pos.getWorldMapInstance().getMapId(), pos.getInstanceId(), pos.getX(), pos.getY(), pos.getZ(),
				pos.getHeading() };
			log.info("asmo: mapId: {}, instanceId: {}, X: {}, Y: {}, Z: {}, H: {}", pos.getMapId(), (int) eventPosAsmodians[1], eventPosAsmodians[2],
				eventPosAsmodians[3], eventPosAsmodians[4], (byte) eventPosAsmodians[5]);
		}
	}

	public static void teleportToEvent(Player player) {
		double[] pos = null;
		if (player.getRace() == Race.ELYOS)
			pos = eventPosElyos;
		else if (player.getRace() == Race.ASMODIANS)
			pos = eventPosAsmodians;

		if (pos == null)
			moveToBindLocation(player);
		else
			teleportTo(player, (int) pos[0], (int) pos[1], (float) pos[2], (float) pos[3], (float) pos[4], (byte) pos[5], TeleportAnimation.FADE_OUT_BEAM);
	}

	/**
	 * Sends a teleport request to the player. He will only be teleported to the Npc if he accepts the request.
	 * 
	 * @return True, if the request was sent. False if he already had an active teleport request.
	 */
	public static boolean sendTeleportRequest(Player player, int npcId) {
		int questionMsgId = 905097; // You will be teleported to %0 Continue?
		RequestResponseHandler<Creature> handler = new RequestResponseHandler<>(null) {

			@Override
			public void acceptRequest(Creature requester, Player responder) {
				teleportToNpc(responder, npcId);
			}
		};

		if (!player.getResponseRequester().putRequest(questionMsgId, handler))
			return false;
		PacketSendUtility.sendPacket(player, new SM_QUESTION_WINDOW(questionMsgId, 0, 0, DataManager.NPC_DATA.getNpcTemplate(npcId).getL10n()));
		return true;
	}

	/**
	 * Executes a teleport that still waits for the client's confirmation.
	 */
	public static void executePendingTeleport(Player player) {
		Future<?> task = player.getController().getTask(TaskId.TELEPORT);
		if (task instanceof PendingTeleport pending && pending.spawnTask.animation() != TeleportAnimation.NONE)
			pending.confirm();
	}

	/**
	 * Cancels a scheduled teleport, including a paid hotspot move or one still waiting for client confirmation.
	 * 
	 * @return The destination of the removed teleport, or null if none was pending, the player died, or the target instance is gone.
	 */
	public static WorldPosition cancelPendingTeleport(Player player) {
		Future<?> task = player.getController().getAndRemoveTask(TaskId.TELEPORT);
		if (task != null && !task.isDone()) {
			task.cancel(false);
			if (task instanceof PendingTeleport pending && pending.spawnTask.canComplete()) {
				SpawnTask t = pending.spawnTask;
				return World.getInstance().createPosition(t.worldId(), t.x(), t.y(), t.z(), t.h(), t.instanceId());
			}
		}
		return null;
	}

	private static final class PendingTeleport extends FutureTask<Void> {

		private final SpawnTask spawnTask;
		private final long earliestCompletion;
		private final AtomicBoolean confirmed = new AtomicBoolean();

		private PendingTeleport(SpawnTask spawnTask) {
			super(spawnTask, null);
			this.spawnTask = spawnTask;
			earliestCompletion = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(MIN_ANIMATION_MILLIS);
		}

		private void confirm() {
			if (isDone() || !confirmed.compareAndSet(false, true))
				return;
			long remaining = earliestCompletion - System.nanoTime();
			if (remaining > 0)
				ThreadPoolManager.getInstance().schedule(this::complete, remaining, TimeUnit.NANOSECONDS);
			else
				complete();
		}

		private void complete() {
			if (spawnTask.player().getController().removeTask(TaskId.TELEPORT, this))
				run();
		}

		@Override
		protected void setException(Throwable t) {
			super.setException(t);
			log.error("Error teleporting {}", spawnTask.player, t);
			if (!spawnTask.restoreFadedOutPlayer())
				spawnTask.player.getClientConnection().close();
		}
	}

	private record SpawnTask(Player player, int worldId, int instanceId, float x, float y, float z, byte h, TeleportAnimation animation,
	                         Runnable onArrive) implements Runnable {

		private boolean canComplete() {
			return !player.isDead() && InstanceService.instanceExists(worldId, instanceId);
		}

		@Override
		public void run() {
			if (!canComplete()) {
				restoreFadedOutPlayer();
				return;
			}
			abortPlayerActions(player);
			// the player only leaves the world now (for animated teleports), so observers see the removal at the actual teleport
			if (player.isSpawned())
				World.getInstance().despawn(player, animation.getDefaultObjectDeleteAnimation());

			int currentWorldId = player.getWorldId();
			int currentInstance = player.getInstanceId();
			if (currentWorldId != worldId || currentInstance != instanceId) {
				ConquerorAndProtectorService.getInstance().onLeaveMap(player);
				InstanceService.onLeaveInstance(player);
			}
			World.getInstance().setPosition(player, worldId, instanceId, x, y, z, h);
			movePetIfAllowed(player, worldId, instanceId, x, y, z, h);

			player.setPortAnimation(animation.getDefaultArrivalAnimation());
			if (onArrive != null)
				onArrive.run();
			if (currentWorldId == worldId && currentInstance == instanceId) {
				// instant teleport when map is the same
				spawnOnSameMap(player);
			} else {
				// teleport with full map reloading, player will spawn via CM_LEVEL_READY
				sendWorldChange(player);
				if (DataManager.WORLD_MAPS_DATA.getTemplate(worldId).isInstance() && !WorldMapType.getWorld(worldId).isPersonal())
					PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_MSG_INSTANCE_DUNGEON_OPENED_FOR_SELF(worldId));
			}
			if (player.isLegionMember() && player.getLegionMember().getWorldId() != worldId)
				LegionService.getInstance().updateMemberInfo(player);
		}

		/**
		 * Restores the character who has faded out from the teleport animation
		 */
		private boolean restoreFadedOutPlayer() {
			if (animation == TeleportAnimation.NONE || !player.isSpawned() || player.isDead())
				return false;
			player.getController().onChangedPlayerAttributes();
			return true;
		}

	}
}
