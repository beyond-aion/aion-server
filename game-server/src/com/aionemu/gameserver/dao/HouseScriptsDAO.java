package com.aionemu.gameserver.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.commons.database.DatabaseFactory;
import com.aionemu.gameserver.model.gameobjects.player.PlayerScripts;

/**
 * @author Rolandas, Neon, Sykra
 */
public class HouseScriptsDAO {

	private static final Logger log = LoggerFactory.getLogger(HouseScriptsDAO.class);

	private static final String INSERT_QUERY = "INSERT INTO `house_scripts` (`house_id`,`script_id`,`script`,`uncompressed_size`) VALUES (?,?,?,?) ON DUPLICATE KEY UPDATE script=VALUES(script), uncompressed_size=VALUES(uncompressed_size)";
	private static final String DELETE_ALL_QUERY = "DELETE FROM `house_scripts` WHERE `house_id`=?";
	private static final String SELECT_QUERY = "SELECT `script_id`, `script`, `uncompressed_size` FROM `house_scripts` WHERE `house_id`=? ORDER BY `date_added`";
	private static final String DELETE_STUDIO_SCRIPTS = "DELETE FROM player_studio_scripts WHERE player_id=?";
	// The join skips a character that is already deleted, its scripts are dropped with the house.
	private static final String SAVE_STUDIO_SCRIPTS = """
		INSERT INTO player_studio_scripts (player_id, script_id, script, uncompressed_size)
		SELECT p.id, s.script_id, s.script, s.uncompressed_size FROM house_scripts s JOIN players p ON p.id=? WHERE s.house_id=?
		ON DUPLICATE KEY UPDATE script=VALUES(script), uncompressed_size=VALUES(uncompressed_size)
		""";
	private static final String RESTORE_STUDIO_SCRIPTS = """
		INSERT INTO house_scripts (house_id, script_id, script, uncompressed_size)
		SELECT ?, script_id, script, uncompressed_size FROM player_studio_scripts WHERE player_id=?
		""";
	private static final String COPY_HOUSE_SCRIPTS = """
		INSERT INTO house_scripts (house_id, script_id, script, uncompressed_size, date_added)
		SELECT ?, script_id, script, uncompressed_size, date_added FROM house_scripts WHERE house_id=?
		""";

	public static boolean storeScript(int houseId, int scriptId, byte[] compressedXML, int uncompressedSize) {
		try (Connection con = DatabaseFactory.getConnection(); PreparedStatement stmt = con.prepareStatement(INSERT_QUERY)) {
			stmt.setInt(1, houseId);
			stmt.setInt(2, scriptId);
			stmt.setBytes(3, compressedXML);
			stmt.setInt(4, uncompressedSize);
			stmt.executeUpdate();
			return true;
		} catch (Exception e) {
			log.error("Could not save script data for houseId: {}", houseId, e);
			return false;
		}
	}

	public static PlayerScripts getPlayerScripts(int houseId) {
		try (Connection con = DatabaseFactory.getConnection()) {
			return getPlayerScripts(con, houseId);
		} catch (SQLException e) {
			log.error("Could not restore script data for houseId: {}", houseId, e);
			return new PlayerScripts(houseId);
		}
	}

	static PlayerScripts getPlayerScripts(Connection con, int houseId) throws SQLException {
		PlayerScripts scripts = new PlayerScripts(houseId);
		try (PreparedStatement stmt = con.prepareStatement(SELECT_QUERY)) {
			stmt.setInt(1, houseId);
			try (ResultSet rset = stmt.executeQuery()) {
				while (rset.next()) {
					scripts.set(rset.getInt("script_id"), rset.getBytes("script"), rset.getInt("uncompressed_size"), false);
				}
			}
		}
		return scripts;
	}

	static void detachFromFieldHouse(Connection con, int houseId, int ownerId) throws SQLException {
		// Slots of the field house replace the same slots kept from an earlier house, other kept slots stay.
		if (ownerId != 0)
			execute(con, SAVE_STUDIO_SCRIPTS, ownerId, houseId);
		execute(con, DELETE_ALL_QUERY, houseId);
	}

	static void restoreStudioScripts(Connection con, int houseId, int ownerId) throws SQLException {
		execute(con, RESTORE_STUDIO_SCRIPTS, houseId, ownerId);
		execute(con, DELETE_STUDIO_SCRIPTS, ownerId);
	}

	static void copyHouseScripts(Connection con, int sourceId, int destinationId) throws SQLException {
		execute(con, COPY_HOUSE_SCRIPTS, destinationId, sourceId);
	}

	private static void execute(Connection con, String sql, int... keys) throws SQLException {
		try (PreparedStatement stmt = con.prepareStatement(sql)) {
			for (int i = 0; i < keys.length; i++)
				stmt.setInt(i + 1, keys[i]);
			stmt.executeUpdate();
		}
	}
}
