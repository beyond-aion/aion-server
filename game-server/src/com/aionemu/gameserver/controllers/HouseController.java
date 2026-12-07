package com.aionemu.gameserver.controllers;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.animations.TeleportAnimation;
import com.aionemu.gameserver.model.gameobjects.HouseObject;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.house.House;
import com.aionemu.gameserver.model.templates.housing.HouseAddress;
import com.aionemu.gameserver.model.templates.housing.HousingLand;
import com.aionemu.gameserver.model.templates.spawns.HouseSpawn;
import com.aionemu.gameserver.model.templates.spawns.SpawnTemplate;
import com.aionemu.gameserver.model.templates.spawns.SpawnType;
import com.aionemu.gameserver.network.aion.serverpackets.SM_HOUSE_UPDATE;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.services.HousingService;
import com.aionemu.gameserver.services.teleport.TeleportService;
import com.aionemu.gameserver.spawnengine.SpawnEngine;
import com.aionemu.gameserver.spawnengine.VisibleObjectSpawner;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * @author Rolandas, Neon
 */
public class HouseController extends VisibleObjectController<House> {

	private static final Logger log = LoggerFactory.getLogger(HouseController.class);
	private NpcState npcState;
	private int npcOwnerId;

	private enum NpcState {
		VACANT, AUCTION, WAITING, OCCUPIED;

		static NpcState of(House house) {
			if (house.getBids() != null)
				return AUCTION;
			if (house.getOwnerId() == 0)
				return VACANT;
			return house.isInactive() ? WAITING : OCCUPIED;
		}

		int getNpcId(SpawnType type, HousingLand land) {
			return switch (type) {
				case MANAGER -> this == AUCTION || this == OCCUPIED ? land.getManagerNpcId() : 0;
				case TELEPORT -> this == AUCTION || this == OCCUPIED ? land.getTeleportNpcId() : 0;
				case SIGN -> switch (this) {
					case VACANT -> 0;
					case AUCTION -> land.getSaleSignNpcId();
					case WAITING -> land.getWaitingSignNpcId();
					case OCCUPIED -> land.getHomeSignNpcId();
				};
				default -> 0;
			};
		}
	}

	@Override
	public void see(VisibleObject object) {
		if (object instanceof Player)
			spawnObjects();
	}

	public void spawnObjects() {
		if (getOwner().getPosition() != null && getOwner().isSpawned() && !getOwner().isInactive()) {
			for (HouseObject<?> obj : getOwner().getRegistry().getSpawnedObjects())
				obj.spawn();
		}
	}

	@Override
	public void onAfterSpawn() {
		// loads scripts and registry from DB if not already initialized
		getOwner().getPlayerScripts();
		getOwner().getRegistry();
		updateHouseNpcs();
		GeoService.getInstance().setHouseDoorState(getOwner().getWorldId(), getOwner().getInstanceId(), getOwner().getAddress().getId(), getOwner().getDoorState());
	}

	public synchronized void updateHouseNpcs() {
		House house = getOwner();
		if (!house.isSpawned() || house.getPosition() == null)
			return;
		int ownerId = house.getOwnerId();
		NpcState state = NpcState.of(house);
		if (state == npcState && ownerId == npcOwnerId)
			return;

		HouseAddress address = house.getAddress();
		List<HouseSpawn> templates = DataManager.HOUSE_NPCS_DATA.getSpawnsByAddress(address.getId());
		if (templates == null) {
			log.warn("Missing npc spawns for house {}", address.getId());
			return;
		}
		// Remove the whole set first so each new NPC is announced with the current owner's name.
		for (HouseSpawn spawn : templates)
			house.updateSpawn(spawn.getType(), null);
		for (HouseSpawn spawn : templates) {
			int npcId = state.getNpcId(spawn.getType(), house.getLand());
			if (npcId != 0)
				house.updateSpawn(spawn.getType(), spawnNpc(spawn, npcId));
		}
		npcState = state;
		npcOwnerId = ownerId;
	}

	@Override
	public synchronized void onDespawn() {
		super.onDespawn();
		npcState = null;
		boolean isReusableStudio = HousingService.getInstance().findStudio(getOwner().getObjectId()) == getOwner();
		if (isReusableStudio) { // save studio and release despawned npcs and the destroyed mapregion / worldmapinstance, since studio stays in RAM
			getOwner().save();
			getOwner().clearSpawns();
			getOwner().setPosition(null);
		}
	}

	public void updateAppearance() {
		PacketSendUtility.broadcastPacket(getOwner(), new SM_HOUSE_UPDATE(getOwner()));
	}

	public void kickVisitors(Player kicker, boolean kickFriends, boolean ownerChanged) {
		String houseZone = getOwner().getName();
		getOwner().getKnownList().forEachPlayer(player -> {
			if (player.getObjectId() == getOwner().getOwnerId())
				return;
			if (!kickFriends && kicker != null && kicker.getFriendList().getFriend(player.getObjectId()) != null)
				return;
			if (player.isInsideZone(houseZone))
				moveOutside(player, ownerChanged);
		});
		if (kicker != null) {
			if (!kickFriends) {
				PacketSendUtility.sendPacket(kicker, SM_SYSTEM_MESSAGE.STR_MSG_HOUSING_ORDER_OUT_WITHOUT_FRIENDS());
			} else {
				PacketSendUtility.sendPacket(kicker, SM_SYSTEM_MESSAGE.STR_MSG_HOUSING_ORDER_OUT_ALL());
			}
		}
	}

	/**
	 * Kicked visitors are moved without a teleport animation, so they can't stay inside by never confirming the teleport.
	 */
	private void moveOutside(Player player, boolean ownerChanged) {
		if (getOwner().getAddress().getExitMapId() != null) {
			HouseAddress address = getOwner().getAddress();
			TeleportService.teleportTo(player, address.getExitMapId(), address.getExitX(), address.getExitY(), address.getExitZ(), (byte) 0,
				TeleportAnimation.NONE);
		} else {
			teleportNearHouseDoor(player, true, TeleportAnimation.NONE);
		}
		if (ownerChanged)
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_MSG_HOUSING_CHANGE_OWNER());
		else
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_MSG_HOUSING_REQUEST_OUT());
	}

	@SuppressWarnings("lossy-conversions")
	public void teleportNearHouseDoor(Player player, boolean outsideHouse) {
		teleportNearHouseDoor(player, outsideHouse, TeleportAnimation.FADE_OUT_BEAM);
	}

	private void teleportNearHouseDoor(Player player, boolean outsideHouse, TeleportAnimation animation) {
		HouseSpawn butler = getOwner().getSpawnTemplate(SpawnType.MANAGER), relationshipCrystal = getOwner().getSpawnTemplate(SpawnType.TELEPORT);
		float x, y, z; // midpoint between butler and relationship crystal, since we currently have no door coordinates in templates
		byte h = PositionUtil.getHeadingTowards(relationshipCrystal.getX(), relationshipCrystal.getY(), butler.getX(), butler.getY());
		h -= 30; // this is the supposed heading towards the door (crystal is right from the door, so offset direction towards butler by 90 degrees)
		x = (butler.getX() + relationshipCrystal.getX()) / 2;
		y = (butler.getY() + relationshipCrystal.getY()) / 2;
		z = Math.max(butler.getZ(), relationshipCrystal.getZ());
		if (outsideHouse) { // offset the midpoint 2.5m behind the butler, to get coords outside the house, near the door
			double radian = Math.toRadians(PositionUtil.convertHeadingToAngle(h));
			x += (float) (Math.cos(radian) * 2.5f);
			y += (float) (Math.sin(radian) * 2.5f);
		} else {
			h = (byte) (h < 60 ? h + 60 : h - 60); // opposite direction (player should look inside house)
		}
		TeleportService.teleportTo(player, getOwner().getWorldId(), getOwner().getInstanceId(), x, y, z, h, animation);
	}

	private Npc spawnNpc(HouseSpawn spawn, int npcId) {
		HouseAddress address = getOwner().getAddress();
		if (spawn.getType() == SpawnType.SIGN) {
			// A sign carries the address without displaying the owner's name.
			SpawnTemplate template = SpawnEngine.newSingleTimeSpawn(address.getMapId(), npcId, spawn.getX(), spawn.getY(), spawn.getZ(), spawn.getH(),
				address.getId());
			return (Npc) SpawnEngine.spawnObject(template, getOwner().getInstanceId());
		}
		SpawnTemplate template = SpawnEngine.newSingleTimeSpawn(address.getMapId(), npcId, spawn.getX(), spawn.getY(), spawn.getZ(), spawn.getH());
		return VisibleObjectSpawner.spawnHouseNpc(template, getOwner().getInstanceId(), getOwner());
	}
}
