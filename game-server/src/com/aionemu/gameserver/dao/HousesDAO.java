package com.aionemu.gameserver.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.commons.database.DatabaseFactory;
import com.aionemu.gameserver.model.gameobjects.Persistable.PersistentState;
import com.aionemu.gameserver.model.gameobjects.player.PlayerScripts;
import com.aionemu.gameserver.model.house.House;
import com.aionemu.gameserver.model.house.HouseDoorState;
import com.aionemu.gameserver.model.templates.housing.Building;
import com.aionemu.gameserver.model.templates.housing.BuildingType;
import com.aionemu.gameserver.model.templates.housing.HouseAddress;
import com.aionemu.gameserver.model.templates.housing.HousingLand;

/**
 * @author Rolandas
 */
public class HousesDAO {

	private static final Logger log = LoggerFactory.getLogger(HousesDAO.class);

	private static final String SELECT_HOUSES_QUERY = "SELECT * FROM houses WHERE address <> 2001 AND address <> 3001";
	private static final String SELECT_STUDIOS_QUERY = "SELECT * FROM houses WHERE address = 2001 OR address = 3001";

	// The first seven columns follow UPDATE_HOUSE_QUERY, so both statements share the parameter indexes.
	private static final String ADD_HOUSE_QUERY = """
		INSERT INTO houses (building_id, player_id, acquire_time, settings, next_pay, sign_notice, id, address) VALUES (?,?,?,?,?,?,?,?)
		""";

	private static final String UPDATE_HOUSE_QUERY = "UPDATE houses SET building_id=?, player_id=?, acquire_time=?, settings=?, next_pay=?, sign_notice=? WHERE id=?";
	private static final String DELETE_HOUSE_QUERY = "DELETE FROM houses WHERE id=?";

	public static int[] getUsedIDs() {
		try (Connection con = DatabaseFactory.getConnection();
				 PreparedStatement stmt = con.prepareStatement("SELECT DISTINCT id FROM houses", ResultSet.TYPE_SCROLL_INSENSITIVE,
					 ResultSet.CONCUR_READ_ONLY)) {
			ResultSet rs = stmt.executeQuery();
			rs.last();
			int count = rs.getRow();
			rs.beforeFirst();
			int[] ids = new int[count];
			for (int i = 0; rs.next(); i++)
				ids[i] = rs.getInt("id");
			return ids;
		} catch (SQLException e) {
			log.error("Can't get list of IDs from houses table", e);
			return null;
		}
	}

	public static void storeHouse(House house) {
		if (house.getPersistentState() != PersistentState.NEW && house.getPersistentState() != PersistentState.UPDATE_REQUIRED)
			return;
		try (Connection con = DatabaseFactory.getConnection()) {
			writeHouse(con, house, house.getBuilding(), house.getOwnerId(), house.getAcquiredTime(), house.getPermissionsForDB(),
				house.getNextPay(), house.getSignNotice());
			house.setPersistentState(PersistentState.UPDATED);
		} catch (Exception e) {
			log.error("Could not store house {}", house.getObjectId(), e);
		}
	}

	private static int writeHouse(Connection con, House house, Building building, int ownerId, Timestamp acquiredTime, int settings,
		Timestamp nextPay, String signNotice) throws SQLException {
		boolean insert = house.getPersistentState() == PersistentState.NEW;
		try (PreparedStatement stmt = con.prepareStatement(insert ? ADD_HOUSE_QUERY : UPDATE_HOUSE_QUERY)) {
			stmt.setInt(1, building.getId());
			stmt.setInt(2, ownerId);
			stmt.setTimestamp(3, acquiredTime);
			stmt.setInt(4, settings);
			stmt.setTimestamp(5, nextPay);
			stmt.setString(6, signNotice);
			stmt.setInt(7, house.getObjectId());
			if (insert)
				stmt.setInt(8, house.getAddress().getId());
			return stmt.executeUpdate();
		}
	}

	public static PlayerScripts changeOwner(House house, int ownerId, Timestamp acquiredTime, HouseDoorState doorState, boolean inactive,
		House previousStudio, boolean closeAuction) {
		int houseId = house.getObjectId();
		try (Connection con = DatabaseFactory.getConnection()) {
			con.setAutoCommit(false);
			try {
				boolean studio = house.isStudio();
				if (studio && ownerId == 0) {
					deleteHouse(con, houseId);
				} else {
					if (writeHouse(con, house, house.getLand().getDefaultBuilding(), ownerId, acquiredTime,
						House.getPermissionsForDB(true, doorState), null, null) != 1)
						throw new SQLException("House row was not written");
					if (studio) {
						HouseScriptsDAO.restoreStudioScripts(con, houseId, ownerId);
					} else {
						// Save the outgoing owner's slots before filling the field house with the incoming owner's slots.
						HouseScriptsDAO.detachFromFieldHouse(con, houseId, house.getOwnerId());
						if (previousStudio != null) {
							HouseScriptsDAO.copyHouseScripts(con, previousStudio.getObjectId(), houseId);
							deleteHouse(con, previousStudio.getObjectId());
						} else if (ownerId != 0 && !inactive) {
							HouseScriptsDAO.restoreStudioScripts(con, houseId, ownerId);
						}
					}
				}
				if (closeAuction)
					HouseBidsDAO.deleteHouseBids(con, houseId);
				PlayerScripts scripts = HouseScriptsDAO.getPlayerScripts(con, houseId);
				con.commit();
				return scripts;
			} catch (SQLException e) {
				try {
					con.rollback();
				} catch (SQLException rollbackError) {
					e.addSuppressed(rollbackError);
				}
				throw e;
			}
		} catch (SQLException e) {
			log.error("Could not change owner of house {} to {}", houseId, ownerId, e);
			return null;
		}
	}

	public static Map<Integer, House> loadHouses(Collection<HousingLand> lands, boolean studios) {
		Map<Integer, House> houses = new HashMap<>();
		Map<Integer, HouseAddress> addressesById = new HashMap<>();
		Map<Integer, List<Building>> buildingsForAddress = new HashMap<>();
		for (HousingLand land : lands) {
			for (HouseAddress address : land.getAddresses()) {
				addressesById.put(address.getId(), address);
				buildingsForAddress.put(address.getId(), land.getBuildings());
			}
		}

		HashMap<Integer, Integer> addressHouseIds = new HashMap<>();

		try (Connection con = DatabaseFactory.getConnection();
				 PreparedStatement stmt = con.prepareStatement(studios ? SELECT_STUDIOS_QUERY : SELECT_HOUSES_QUERY)) {
			try (ResultSet rset = stmt.executeQuery()) {
				while (rset.next()) {
					int houseId = rset.getInt("id");
					int buildingId = rset.getInt("building_id");
					HouseAddress address = addressesById.get(rset.getInt("address"));
					Building building = null;
					for (Building b : buildingsForAddress.get(address.getId())) {
						if (b.getId() == buildingId) {
							building = b;
							break;
						}
					}

					House house;
					if (building == null) {
						log.warn("Missing building type for address {}", address.getId());
						continue;
					} else if (addressHouseIds.containsKey(address.getId())) {
						log.warn("Duplicate house address {}!", address.getId());
						continue;
					} else {
						house = new House(houseId, building, address, 0);
						if (building.getType() == BuildingType.PERSONAL_FIELD)
							addressHouseIds.put(address.getId(), houseId);
					}

					house.setOwnerId(rset.getInt("player_id"));
					house.setAcquiredTime(rset.getTimestamp("acquire_time"));
					house.setPermissionsFromDB(rset.getInt("settings"));
					house.setNextPay(rset.getTimestamp("next_pay"));
					house.setSignNotice(rset.getString("sign_notice"));
					house.setPersistentState(PersistentState.UPDATED);

					int id = studios ? house.getOwnerId() : address.getId();
					houses.put(id, house);
				}
			}
		} catch (Exception e) {
			log.error("Could not load houses", e);
		}
		return houses;
	}

	private static void deleteHouse(Connection con, int houseId) throws SQLException {
		try (PreparedStatement stmt = con.prepareStatement(DELETE_HOUSE_QUERY)) {
			stmt.setInt(1, houseId);
			stmt.executeUpdate();
		}
	}

}
