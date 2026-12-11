package com.aionemu.gameserver.services;

import java.sql.Timestamp;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.configs.main.HousingConfig;
import com.aionemu.gameserver.dao.HousesDAO;
import com.aionemu.gameserver.dao.PlayerDAO;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.Race;
import com.aionemu.gameserver.model.gameobjects.Letter;
import com.aionemu.gameserver.model.gameobjects.Persistable.PersistentState;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.player.PlayerScripts;
import com.aionemu.gameserver.model.house.House;
import com.aionemu.gameserver.model.house.HouseDoorState;
import com.aionemu.gameserver.model.templates.housing.Building;
import com.aionemu.gameserver.model.templates.housing.BuildingType;
import com.aionemu.gameserver.model.templates.housing.HouseAddress;
import com.aionemu.gameserver.network.aion.serverpackets.SM_HOUSE_ACQUIRE;
import com.aionemu.gameserver.network.aion.serverpackets.SM_HOUSE_OWNER_INFO;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.spawnengine.SpawnEngine;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.idfactory.IDFactory;
import com.aionemu.gameserver.world.World;
import com.aionemu.gameserver.world.WorldMapInstance;
import com.aionemu.gameserver.world.WorldPosition;

/**
 * @author Rolandas, Neon
 */
public class HousingService {

	private static final Logger log = LoggerFactory.getLogger(HousingService.class);
	// Contains all houses by their addresses
	private final Map<Integer, House> customHouses;
	private final Map<Integer, House> studios;

	private static class SingletonHolder {

		protected static final HousingService instance = new HousingService();
	}

	public static HousingService getInstance() {
		return SingletonHolder.instance;
	}

	private HousingService() {
		customHouses = new ConcurrentHashMap<>(HousesDAO.loadHouses(DataManager.HOUSE_DATA.getLands(), false));
		studios = new ConcurrentHashMap<>(HousesDAO.loadHouses(DataManager.HOUSE_DATA.getLands(), true));
		updateInactiveStateForAllHouses();
		revokeOwnershipOfDeletedPlayers();
		log.info("Loaded {} houses and {} studios", customHouses.size(), studios.size());
	}

	private void revokeOwnershipOfDeletedPlayers() {
		Set<Integer> playerIds = IntStream.of(PlayerDAO.getUsedIDs()).boxed().collect(Collectors.toSet());
		Stream.concat(customHouses.values().stream(), studios.values().stream()).forEach(house -> {
			// houses table has no player_id foreign key because houses need to stay in DB even on player deletion (to keep bidding possible for example)
			if (house.getOwnerId() > 0 && !playerIds.contains(house.getOwnerId())) {
				log.warn("Player with ID {} got deleted from DB, revoking house ownership for house {}", house.getOwnerId(), house.getAddress().getId());
				changeOwner(house, 0);
			}
		});
	}

	private void updateInactiveStateForAllHouses() {
		customHouses.values().stream().mapToInt(House::getOwnerId).distinct().forEach(this::updateInactiveStateForPlayerHouses);
	}

	/**
	 * Only for server start. Doesn't send packets or reloads house registries because it should only be run once on init.
	 */
	private void updateInactiveStateForPlayerHouses(int playerObjId) {
		Stream<House> houses = customHouses.values().stream().filter(house -> house.getOwnerId() == playerObjId);
		if (playerObjId == 0) { // not occupied houses
			houses.forEach(house -> house.setInactive(false));
		} else {
			List<House> housesSortedByAcquireDate = houses.sorted(Comparator.comparing(House::getAcquiredTime)).collect(Collectors.toList());
			for (int i = 0; i < housesSortedByAcquireDate.size(); i++)
				housesSortedByAcquireDate.get(i).setInactive(i != 0); // first house (oldest) should be active, rest inactive
		}
	}

	public boolean changeOwner(House house, int newOwnerId) {
		return changeOwner(house, newOwnerId, false);
	}

	public synchronized boolean transferAuctionedHouse(House house, int sellerId, int newOwnerId) {
		return house.getOwnerId() == sellerId && changeOwner(house, newOwnerId, true);
	}

	private synchronized boolean changeOwner(House house, int newOwnerId, boolean closeAuction) {
		int oldOwnerId = house.getOwnerId();
		if (oldOwnerId == newOwnerId)
			return true;

		boolean studio = house.isStudio();
		House previousStudio = studio ? null : studios.get(newOwnerId);
		boolean inactive = !studio && newOwnerId != 0 && customHouses.values().stream()
			.anyMatch(owned -> owned.getOwnerId() == newOwnerId);
		Timestamp acquiredTime = newOwnerId == 0 ? null : new Timestamp(System.currentTimeMillis());
		HouseDoorState doorState = HouseDoorState.forOwnership(newOwnerId, inactive, !closeAuction && house.getBids() != null);
		Building defaultBuilding = house.getLand().getDefaultBuilding();
		boolean buildingChanged = defaultBuilding != house.getBuilding();
		synchronized (house) {
			PlayerScripts scripts = storeOwnerChange(house, newOwnerId, acquiredTime, doorState, inactive, previousStudio, closeAuction);
			if (scripts == null)
				return false;
			house.setPlayerScripts(scripts);
			if (studio && newOwnerId == 0) {
				removeStudio(house);
			} else {
				house.resetRegistry();
				if (closeAuction)
					house.setBids(null, false);
				house.setOwnerId(newOwnerId);
				house.setInactive(inactive);
				house.setDoorState(doorState);
				house.setShowOwnerName(true);
				house.setSignNotice(null);
				house.setAcquiredTime(acquiredTime);
				house.setNextPay(null);
				if (buildingChanged)
					house.setBuilding(defaultBuilding);
				house.setPersistentState(PersistentState.UPDATED);
				if (studio)
					studios.put(newOwnerId, house);
			}
		}
		if (studio && newOwnerId == 0) {
			house.getController().kickVisitors(null, true, true);
			notifyAboutOwnerChange(oldOwnerId, house.getAddress().getId(), false);
			return true;
		}
		House newHouseOfOldOwner = findInactiveHouse(oldOwnerId); // other house of seller that should get activated
		if (newHouseOfOldOwner != null) {
			newHouseOfOldOwner.setInactive(false);
			newHouseOfOldOwner.reloadHouseRegistry();
			newHouseOfOldOwner.getController().updateHouseNpcs();
			newHouseOfOldOwner.getController().updateAppearance();
		}
		if (previousStudio != null) {
			previousStudio.getController().kickVisitors(null, true, true);
			notifyAboutOwnerChange(newOwnerId, previousStudio.getAddress().getId(), false);
		}
		notifyAboutOwnerChange(oldOwnerId, house.getAddress().getId(), false);
		notifyAboutOwnerChange(newOwnerId, house.getAddress().getId(), true);
		if (house.getPosition() != null && house.isSpawned()) {
			if (buildingChanged)
				house.getController().spawnObjects();
			house.getController().updateHouseNpcs();
			house.getController().updateAppearance();
			house.getController().kickVisitors(null, true, true);
		}
		return true;
	}

	/**
	 * Writes the owner change to the database. The studio the new owner leaves stays locked until it is removed, so a script saved in it at the same
	 * time can not land after its scripts were moved into the house.
	 *
	 * @return The scripts of the house after the change, or null if nothing was written.
	 */
	private PlayerScripts storeOwnerChange(House house, int newOwnerId, Timestamp acquiredTime, HouseDoorState doorState, boolean inactive,
		House previousStudio, boolean closeAuction) {
		if (previousStudio == null)
			return HousesDAO.changeOwner(house, newOwnerId, acquiredTime, doorState, inactive, null, closeAuction);
		synchronized (previousStudio) {
			PlayerScripts scripts = HousesDAO.changeOwner(house, newOwnerId, acquiredTime, doorState, inactive, previousStudio, closeAuction);
			if (scripts != null)
				removeStudio(previousStudio);
			return scripts;
		}
	}

	private void notifyAboutOwnerChange(int ownerId, int addressId, boolean isNewOwner) {
		if (ownerId == 0)
			return;
		Player player = World.getInstance().getPlayer(ownerId);
		if (player != null) {
			player.resetHouses();
			if (!isNewOwner)
				PacketSendUtility.sendPacket(player, new SM_HOUSE_ACQUIRE(player.getObjectId(), addressId, false));
			PacketSendUtility.sendPacket(player, new SM_HOUSE_OWNER_INFO(player));
			if (isNewOwner)
				PacketSendUtility.sendPacket(player, new SM_HOUSE_ACQUIRE(player.getObjectId(), addressId, true));
		}
	}

	public void spawnHouses(WorldMapInstance instance, int registeredId) {
		if (registeredId > 0) {
			spawnStudio(instance.getMapId(), instance.getInstanceId(), registeredId);
			return;
		}
		// a house is one object per address for the whole server, so a map's houses can only live in its first twin
		if (instance.getInstanceId() > 1)
			return;
		int spawnedCounter = 0;
		for (HouseAddress address : DataManager.HOUSE_DATA.getAddresses(instance.getMapId())) {
			if (address.getLand().getDefaultBuilding().getType() == BuildingType.PERSONAL_INS)
				continue; // ignore studios

			House customHouse = customHouses.get(address.getId());
			if (customHouse == null) {
				customHouse = new House(address, instance.getInstanceId());
				// house without owner when acquired will be inserted to DB
				customHouse.setPersistentState(PersistentState.NEW);
				customHouses.put(address.getId(), customHouse);
			}
			WorldPosition position = World.getInstance().createPosition(address.getMapId(), address.getX(), address.getY(), address.getZ(), (byte) 0,
				instance.getInstanceId());
			customHouse.setPosition(position);
			SpawnEngine.bringIntoWorld(customHouse);
			spawnedCounter++;
		}
		if (spawnedCounter > 0) {
			log.info("Spawned {} houses in {}", spawnedCounter, instance);
		}
	}

	private void spawnStudio(int worldId, int instanceId, int registeredId) {
		House studio = getPlayerStudio(registeredId);
		if (studio == null || studio.getAddress().getMapId() != worldId)
			return;
		if (studio.getPosition() == null || studio.getInstanceId() != instanceId) {
			HouseAddress addr = studio.getAddress();
			studio.setPosition(World.getInstance().createPosition(addr.getMapId(), addr.getX(), addr.getY(), addr.getZ(), (byte) 0, instanceId));
			SpawnEngine.bringIntoWorld(studio);
		}
	}

	public List<House> findPlayerHouses(int playerObjId) {
		House studio = studios.get(playerObjId);
		if (studio != null)
			return Collections.singletonList(studio);
		List<House> houses = new ArrayList<>();
		for (House house : customHouses.values()) {
			if (house.getOwnerId() == playerObjId)
				houses.add(house);
		}
		return houses;
	}

	/**
	 * @return The players studio or current active house.
	 */
	public House findActiveHouse(int playerObjId) {
		House studio = studios.get(playerObjId);
		if (studio != null)
			return studio;
		for (House house : customHouses.values()) {
			if (house.getOwnerId() == playerObjId && !house.isInactive())
				return house;
		}
		return null;
	}

	/**
	 * @return The players current inactive house.
	 */
	public House findInactiveHouse(int playerObjId) {
		for (House house : customHouses.values()) {
			if (house.getOwnerId() == playerObjId && house.isInactive())
				return house;
		}
		return null;
	}

	public House getHouseByAddress(int address) {
		return customHouses.get(address);
	}

	public House getPlayerStudio(int playerId) {
		return studios.get(playerId);
	}

	private void removeStudio(House studio) {
		studio.resetRegistry();
		int ownerId = studio.getOwnerId();
		studio.setOwnerId(0);
		studios.remove(ownerId, studio);
		studio.setPersistentState(PersistentState.DELETED);
	}

	public void registerPlayerStudio(Player player) {
		createStudio(player, false);
	}

	public void recreatePlayerStudio(Player player) {
		createStudio(player, true);
	}

	private synchronized void createStudio(Player player, boolean chargeFee) {
		if (!player.getHouses().isEmpty()) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_MSG_HOUSING_INS_CANT_OWN_MORE_HOUSE());
			return;
		}
		HouseAddress address = DataManager.HOUSE_DATA.getStudioAddress(player.getRace());
		long price = chargeFee ? address.getLand().getSaleOptions().getGoldPrice() : 0;
		if (price != 0 && !player.getInventory().tryDecreaseKinah(price)) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_NOT_ENOUGH_MONEY());
			return;
		}

		House studio = new House(address, 0);
		studio.setPersistentState(PersistentState.NEW);
		if (!changeOwner(studio, player.getObjectId())) {
			if (price != 0)
				player.getInventory().increaseKinah(price);
			IDFactory.getInstance().releaseId(studio.getObjectId());
			return;
		}

		PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_MSG_HOUSING_INS_OWN_SUCCESS());
	}

	public boolean canOwnHouse(Player player, boolean notify) {
		int questId = player.getRace() == Race.ELYOS ? 18802 : 28802;
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs == null || qs.getStatus() != QuestStatus.COMPLETE) {
			if (notify)
				PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_MSG_HOUSING_CANT_OWN_NOT_COMPLETE_QUEST(questId));
			return false;
		}
		return true;
	}

	public void switchHouseBuilding(House currentHouse, int newBuildingId) {
		currentHouse.setBuilding(DataManager.HOUSE_BUILDING_DATA.getBuilding(newBuildingId));
		currentHouse.save();
		currentHouse.reloadHouseRegistry(); // load new defaults
		currentHouse.getController().spawnObjects();
	}

	public List<House> getCustomHouses() {
		return new ArrayList<>(customHouses.values());
	}

	public House findHouse(int objId) {
		for (House house : customHouses.values()) {
			if (house.getObjectId() == objId)
				return house;
		}
		return null;
	}

	public House findStudio(int objId) {
		for (House studio : studios.values()) {
			if (studio.getObjectId() == objId)
				return studio;
		}
		return null;
	}

	public void onPlayerDeleted(int playerObjId) {
		HousingBidService.getInstance().disableBids(playerObjId);
		findPlayerHouses(playerObjId).forEach(house -> changeOwner(house, 0));
	}

	public void onPlayerLogin(Player player) {
		House activeHouse = player.getActiveHouse();
		if (activeHouse != null) {
			if (HousingConfig.ENABLE_HOUSE_PAY && activeHouse.getNextPay() != null && activeHouse.getNextPay().getTime() <= System.currentTimeMillis())
				PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_MSG_HOUSING_OVERDUE());
		} else {
			for (Letter letter : player.getMailbox().getNewSystemLetters("$$HS_OVERDUE_")) {
				if (letter.getSenderName().endsWith("FINAL") || letter.getSenderName().endsWith("3RD")) {
					PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_MSG_HOUSING_SEQUESTRATE());
					break;
				}
			}
		}
		PacketSendUtility.sendPacket(player, new SM_HOUSE_OWNER_INFO(player));
	}
}
