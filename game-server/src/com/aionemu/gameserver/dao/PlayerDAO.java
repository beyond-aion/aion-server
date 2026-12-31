package com.aionemu.gameserver.dao;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.commons.database.DB;
import com.aionemu.commons.database.DatabaseFactory;
import com.aionemu.commons.database.IUStH;
import com.aionemu.commons.database.ParamReadStH;
import com.aionemu.gameserver.configs.main.GSConfig;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.Gender;
import com.aionemu.gameserver.model.PlayerClass;
import com.aionemu.gameserver.model.Race;
import com.aionemu.gameserver.model.account.PlayerAccountData;
import com.aionemu.gameserver.model.gameobjects.player.Mailbox;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.player.PlayerCommonData;
import com.aionemu.gameserver.model.team.legion.LegionRank;
import com.aionemu.gameserver.world.World;

/**
 * Class that is responsible for storing/loading player data
 * 
 * @author SoulKeeper, Saelya, cura, KID, xTz
 */
public class PlayerDAO {

	private static final Logger log = LoggerFactory.getLogger(PlayerDAO.class);

	public static boolean isNameUsed(String name) {
		try (Connection con = DatabaseFactory.getConnection();
				 PreparedStatement stmt = con.prepareStatement("SELECT count(id) as cnt FROM players WHERE ? = players.name")) {
			stmt.setString(1, name);
			ResultSet rs = stmt.executeQuery();
			rs.next();
			return rs.getInt("cnt") > 0;
		} catch (SQLException e) {
			log.error("Can't check if name {} is used, returning positive result", name, e);
			return true;
		}
	}

	/**
	 * An open world twin is stored as a world id of its own, so that the player returns to the same channel after a relog.
	 */
	private static int toStoredWorldId(Player player) {
		int worldId = player.getWorldId();
		if (!World.getInstance().isValidTwinId(worldId, player.getInstanceId()))
			return worldId;
		return worldId + player.getInstanceId() - 1;
	}

	/**
	 * Splits the stored world id back into the map id and the channel. Everything else in the server only knows the map id.
	 */
	private static void applyStoredWorldId(PlayerCommonData cd, int storedWorldId) {
		int channel = storedWorldId % 100;
		cd.setMapId(storedWorldId - channel);
		cd.setInstanceId(channel + 1);
	}

	public static void storePlayer(Player player) {
		try (Connection con = DatabaseFactory.getConnection();
				 PreparedStatement stmt = con.prepareStatement(
					 """
					 UPDATE players SET name=?, exp=?, recoverexp=?, x=?, y=?, z=?, heading=?, world_id=?, gender=?, race=?, player_class=?,
					     quest_expands=?, npc_expands=?, item_expands=?, wh_npc_expands=?, wh_bonus_expands=?, note=?, title_id=?, bonus_title_id=?,
					     dp=?, soul_sickness=?, mailbox_letters=?, reposte_energy=?, pvp_exp=?, ap_from_users=?, salvation_energy=?, play_time=?,
					     level_up_play_time=?, mentor_flag_time=?, world_owner=?, hotspot_cooldown_end=?
					 WHERE id=?
					 """)) {
			PlayerCommonData pcd = player.getCommonData();
			stmt.setString(1, pcd.getName());
			stmt.setLong(2, pcd.getExp());
			stmt.setLong(3, pcd.getExpRecoverable());
			stmt.setFloat(4, player.getX());
			stmt.setFloat(5, player.getY());
			stmt.setFloat(6, player.getZ());
			stmt.setInt(7, player.getHeading());
			stmt.setInt(8, toStoredWorldId(player));
			stmt.setString(9, pcd.getGender().toString());
			stmt.setString(10, pcd.getRace().toString());
			stmt.setString(11, pcd.getPlayerClass().toString());
			stmt.setInt(12, pcd.getQuestExpands());
			stmt.setInt(13, pcd.getNpcExpands());
			stmt.setInt(14, pcd.getItemExpands());
			stmt.setInt(15, pcd.getWhNpcExpands());
			stmt.setInt(16, pcd.getWhBonusExpands());
			stmt.setString(17, pcd.getNote());
			stmt.setInt(18, pcd.getTitleId());
			stmt.setInt(19, pcd.getBonusTitleId());
			stmt.setInt(20, pcd.getDp());
			stmt.setInt(21, pcd.getDeathCount());
			Mailbox mailBox = player.getMailbox();
			int mails = mailBox != null ? mailBox.size() : pcd.getMailboxLetters();
			stmt.setInt(22, mails);
			stmt.setLong(23, pcd.getCurrentReposeEnergy());
			stmt.setLong(24, pcd.getPvpExp());
			stmt.setLong(25, pcd.getApFromUsers());
			stmt.setLong(26, pcd.getSalvationEnergy());
			stmt.setInt(27, pcd.getPlayTime());
			stmt.setInt(28, pcd.getLevelUpPlayTime());
			stmt.setInt(29, pcd.getMentorFlagTime());
			stmt.setInt(30, pcd.getWorldOwnerId());
			stmt.setLong(31, pcd.getHotspotCooldownEnd());
			stmt.setInt(32, player.getObjectId());
			stmt.execute();
		} catch (Exception e) {
			log.error("Error saving {}", player, e);
		}
	}

	public static boolean saveNewPlayer(Player player, int accountId, String accountName) {
		try (Connection con = DatabaseFactory.getConnection();
				 PreparedStatement stmt = con.prepareStatement(
					 "INSERT INTO players(id, `name`, account_id, account_name, x, y, z, heading, world_id, gender, race, player_class , quest_expands, npc_expands, item_expands, wh_npc_expands, wh_bonus_expands, online) "
						 + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)")) {
			stmt.setInt(1, player.getObjectId());
			stmt.setString(2, player.getName());
			stmt.setInt(3, accountId);
			stmt.setString(4, accountName);
			stmt.setFloat(5, player.getCommonData().getX());
			stmt.setFloat(6, player.getCommonData().getY());
			stmt.setFloat(7, player.getCommonData().getZ());
			stmt.setInt(8, player.getCommonData().getHeading());
			stmt.setInt(9, player.getCommonData().getMapId());
			stmt.setString(10, player.getGender().toString());
			stmt.setString(11, player.getRace().toString());
			stmt.setString(12, player.getPlayerClass().toString());
			stmt.setInt(13, player.getQuestExpands());
			stmt.setInt(14, player.getNpcExpands());
			stmt.setInt(15, player.getItemExpands());
			stmt.setInt(16, player.getWhNpcExpands());
			stmt.setInt(17, player.getWhBonusExpands());
			stmt.execute();
		} catch (Exception e) {
			log.error("Error saving new {}", player, e);
			return false;
		}
		return true;
	}

	public static PlayerCommonData loadPlayerCommonDataByName(String name) {
		int playerObjId = 0;

		try (Connection con = DatabaseFactory.getConnection(); PreparedStatement stmt = con.prepareStatement("SELECT id FROM players WHERE name = ?")) {
			stmt.setString(1, name);
			try (ResultSet rset = stmt.executeQuery()) {
				if (rset.next())
					playerObjId = rset.getInt("id");
			}
		} catch (Exception e) {
			log.error("Could not restore playerId data for player name: {} from DB: {}", name, e.getMessage(), e);
		}

		if (playerObjId == 0) {
			return null;
		}
		return loadPlayerCommonData(playerObjId);
	}

	public static PlayerCommonData loadPlayerCommonData(int playerObjId) {
		PlayerCommonData cd = null;
		long exp = 0;
		boolean online = false;
		try (Connection con = DatabaseFactory.getConnection(); PreparedStatement stmt = con.prepareStatement("SELECT * FROM players WHERE id = ?")) {
			stmt.setInt(1, playerObjId);
			try (ResultSet resultSet = stmt.executeQuery()) {
				if (resultSet.next()) {
					cd = new PlayerCommonData(playerObjId);
					cd.setName(resultSet.getString("name"));
					cd.setPlayerClass(PlayerClass.valueOf(resultSet.getString("player_class")));
					exp = resultSet.getLong("exp");
					cd.setRecoverableExp(resultSet.getLong("recoverexp"));
					cd.setRace(Race.valueOf(resultSet.getString("race")));
					cd.setGender(Gender.valueOf(resultSet.getString("gender")));
					cd.setLastOnline(resultSet.getTimestamp("last_online"));
					cd.setNote(resultSet.getString("note"));
					cd.setQuestExpands(resultSet.getInt("quest_expands"));
					cd.setNpcExpands(resultSet.getInt("npc_expands"));
					cd.setItemExpands(resultSet.getInt("item_expands"));
					cd.setTitleId(resultSet.getInt("title_id"));
					cd.setBonusTitleId(resultSet.getInt("bonus_title_id"));
					cd.setWhNpcExpands(resultSet.getInt("wh_npc_expands"));
					cd.setWhBonusExpands(resultSet.getInt("wh_bonus_expands"));
					online = resultSet.getBoolean("online");
					cd.setMailboxLetters(resultSet.getInt("mailbox_letters"));
					cd.setDp(resultSet.getInt("dp"));
					cd.setDeathCount(resultSet.getInt("soul_sickness"));
					cd.setCurrentReposeEnergy(resultSet.getLong("reposte_energy"));
					cd.setPvpExp(resultSet.getLong("pvp_exp"));
					cd.setApFromUsers(resultSet.getLong("ap_from_users"));
					cd.setCurrentSalvationPoints(resultSet.getLong("salvation_energy"));
					cd.setPlayTime(resultSet.getInt("play_time"));
					cd.setLevelUpPlayTime(resultSet.getInt("level_up_play_time"));
					cd.setX(resultSet.getFloat("x"));
					cd.setY(resultSet.getFloat("y"));
					cd.setZ(resultSet.getFloat("z"));
					cd.setHeading(resultSet.getByte("heading"));
					applyStoredWorldId(cd, resultSet.getInt("world_id"));
					cd.setWorldOwnerId(resultSet.getInt("world_owner"));
					cd.setHotspotCooldownEnd(resultSet.getLong("hotspot_cooldown_end"));
					cd.setMentorFlagTime(resultSet.getInt("mentor_flag_time"));
					cd.setLastTransferTime(resultSet.getLong("last_transfer_time"));
				}
			}
		} catch (Exception e) {
			log.error("Could not load PlayerCommonData data for player: {}", playerObjId, e);
			return null;
		}
		if (cd != null) {
			// loads the quests to find out if the player is a daeva, so it must not run while the connection above is in use. Otherwise, a few
			// simultaneous logins take all connections of the pool and wait for each other until they time out
			cd.setExp(exp);
			cd.setOnline(online); // after the exp, since setExp only looks for the daeva status of offline players
		}
		return cd;
	}

	/**
	 * Removes player and all related data (via CASCADE DELETION)
	 */
	public static void deletePlayer(int playerId) {
		PreparedStatement statement = DB.prepareStatement("DELETE FROM players WHERE id = ?");
		try {
			statement.setInt(1, playerId);
		} catch (SQLException e) {
			log.error("Some crap, can't set int parameter to PreparedStatement", e);
		}
		DB.executeUpdateAndClose(statement);
	}

	public static List<Integer> getPlayerOidsOnAccount(int accountId) {
		List<Integer> result = new ArrayList<>();
		boolean success = DB.select("SELECT id FROM players WHERE account_id = ?", new ParamReadStH() {

			@Override
			public void handleRead(ResultSet resultSet) throws SQLException {
				while (resultSet.next()) {
					result.add(resultSet.getInt("id"));
				}
			}

			@Override
			public void setParams(PreparedStatement preparedStatement) throws SQLException {
				preparedStatement.setInt(1, accountId);
			}
		});

		return success ? result : null;
	}

	public static List<Integer> getPlayerOidsOnAccount(int accountId, long exp) {
		List<Integer> result = new ArrayList<>();
		boolean success = DB.select("SELECT id FROM players WHERE account_id = ? AND exp <= ?", new ParamReadStH() {

			@Override
			public void handleRead(ResultSet resultSet) throws SQLException {
				while (resultSet.next()) {
					result.add(resultSet.getInt("id"));
				}
			}

			@Override
			public void setParams(PreparedStatement preparedStatement) throws SQLException {
				preparedStatement.setInt(1, accountId);
				preparedStatement.setLong(2, exp);
			}
		});

		return success ? result : null;
	}

	public static void setCreationDeletionTime(PlayerAccountData acData) {
		DB.select("SELECT creation_date, deletion_date FROM players WHERE id = ?", new ParamReadStH() {

			@Override
			public void setParams(PreparedStatement stmt) throws SQLException {
				stmt.setInt(1, acData.getPlayerCommonData().getPlayerObjId());
			}

			@Override
			public void handleRead(ResultSet rset) throws SQLException {
				rset.next();

				acData.setDeletionDate(rset.getTimestamp("deletion_date"));
				acData.setCreationDate(rset.getTimestamp("creation_date"));
			}
		});
	}

	public static void updateDeletionTime(int objectId, Timestamp deletionDate) {
		DB.insertUpdate("UPDATE players set deletion_date = ? where id = ?", new IUStH() {

			@Override
			public void handleInsertUpdate(PreparedStatement preparedStatement) throws SQLException {
				preparedStatement.setTimestamp(1, deletionDate);
				preparedStatement.setInt(2, objectId);
				preparedStatement.execute();
			}
		});
	}

	public static void storeCreationTime(int objectId, Timestamp creationDate) {
		DB.insertUpdate("UPDATE players set creation_date = ? where id = ?", new IUStH() {

			@Override
			public void handleInsertUpdate(PreparedStatement preparedStatement) throws SQLException {
				preparedStatement.setTimestamp(1, creationDate);
				preparedStatement.setInt(2, objectId);
				preparedStatement.execute();
			}
		});
	}

	public static void storeLastOnlineTime(int objectId, Timestamp lastOnline) {
		DB.insertUpdate("UPDATE players set last_online = ? where id = ?", new IUStH() {

			@Override
			public void handleInsertUpdate(PreparedStatement preparedStatement) throws SQLException {
				preparedStatement.setTimestamp(1, lastOnline);
				preparedStatement.setInt(2, objectId);
				preparedStatement.execute();
			}
		});
	}

	public static int[] getUsedIDs() {
		try (Connection con = DatabaseFactory.getConnection();
				 PreparedStatement stmt = con.prepareStatement("SELECT id FROM players", ResultSet.TYPE_SCROLL_INSENSITIVE, ResultSet.CONCUR_READ_ONLY)) {
			ResultSet rs = stmt.executeQuery();
			rs.last();
			int count = rs.getRow();
			rs.beforeFirst();
			int[] ids = new int[count];
			for (int i = 0; rs.next(); i++)
				ids[i] = rs.getInt("id");
			return ids;
		} catch (SQLException e) {
			log.error("Can't get list of IDs from players table", e);
			return null;
		}
	}

	public static boolean isOnline(int playerId) {
		try (Connection con = DatabaseFactory.getConnection(); PreparedStatement stmt = con.prepareStatement("SELECT online FROM players WHERE id=?")) {
			stmt.setInt(1, playerId);
			ResultSet rs = stmt.executeQuery();
			if (rs.next())
				return rs.getBoolean("online");
		} catch (SQLException e) {
			log.error("Can't get online state of player {}", playerId, e);
		}
		return false;
	}

	public static void onlinePlayer(Player player, boolean online) {
		DB.insertUpdate("UPDATE players SET online=? WHERE id=?", new IUStH() {

			@Override
			public void handleInsertUpdate(PreparedStatement stmt) throws SQLException {
				stmt.setBoolean(1, online);
				stmt.setInt(2, player.getObjectId());
				stmt.execute();
			}
		});
	}

	public static void setAllPlayersOffline() {
		DB.insertUpdate("UPDATE players SET online=?", new IUStH() {

			@Override
			public void handleInsertUpdate(PreparedStatement stmt) throws SQLException {
				stmt.setBoolean(1, false);
				stmt.execute();
			}
		});
	}

	public static String getPlayerNameByObjId(int playerObjId) {
		String[] result = new String[1];
		DB.select("SELECT name FROM players WHERE id = ?", new ParamReadStH() {

			@Override
			public void handleRead(ResultSet arg0) throws SQLException {
				if (arg0.next())
					result[0] = arg0.getString("name");
			}

			@Override
			public void setParams(PreparedStatement arg0) throws SQLException {
				arg0.setInt(1, playerObjId);
			}
		});
		return result[0];
	}

	public static int getPlayerIdByName(String playerName) {
		int[] result = new int[1];
		DB.select("SELECT id FROM players WHERE name = ?", new ParamReadStH() {

			@Override
			public void handleRead(ResultSet arg0) throws SQLException {
				if (arg0.next())
					result[0] = arg0.getInt("id");
			}

			@Override
			public void setParams(PreparedStatement arg0) throws SQLException {
				arg0.setString(1, playerName);
			}
		});
		return result[0];
	}

	public static int getAccountIdByName(String name) {
		try (Connection con = DatabaseFactory.getConnection();
				 PreparedStatement stmt = con.prepareStatement("SELECT `account_id` FROM `players` WHERE `name` = ?")) {
			stmt.setString(1, name);
			try (ResultSet rs = stmt.executeQuery()) {
				if (rs.next())
					return rs.getInt("account_id");
			}
		} catch (Exception e) {
			log.error("", e);
		}
		return 0;
	}

	public static int getAccountId(int playerId) {
		try (Connection con = DatabaseFactory.getConnection();
				 PreparedStatement stmt = con.prepareStatement("SELECT `account_id` FROM `players` WHERE `id` = ?")) {
			stmt.setInt(1, playerId);
			try (ResultSet rs = stmt.executeQuery()) {
				if (rs.next())
					return rs.getInt("account_id");
			}
		} catch (Exception e) {
			log.error("", e);
		}
		return 0;
	}

	public static void storePlayerName(PlayerCommonData recipientCommonData) {
		try (Connection con = DatabaseFactory.getConnection(); PreparedStatement stmt = con.prepareStatement("UPDATE players SET name=? WHERE id=?")) {
			stmt.setString(1, recipientCommonData.getName());
			stmt.setInt(2, recipientCommonData.getPlayerObjId());
			stmt.execute();
		} catch (Exception e) {
			log.error("Error saving playerName: {} {}", recipientCommonData.getPlayerObjId(), recipientCommonData.getName(), e);
		}
	}

	public static int getCharacterCountOnAccount(int accountId) {
		try (Connection con = DatabaseFactory.getConnection();
				 PreparedStatement stmt = con.prepareStatement(
					 "SELECT COUNT(*) AS cnt FROM `players` WHERE `account_id` = ? AND (players.deletion_date IS NULL || players.deletion_date > CURRENT_TIMESTAMP)")) {
			stmt.setInt(1, accountId);
			try (ResultSet rs = stmt.executeQuery()) {
				rs.next();
				return rs.getInt("cnt");
			}
		} catch (Exception e) {
			return 0;
		}
	}

	public static int getCharacterCountForRace(Race race) {
		try (Connection con = DatabaseFactory.getConnection();
				 PreparedStatement stmt = con
					 .prepareStatement("SELECT COUNT(DISTINCT(`account_id`)) AS `count` FROM `players` WHERE `race` = ? AND `exp` >= ?")) {
			stmt.setString(1, race.name());
			stmt.setLong(2, DataManager.PLAYER_EXPERIENCE_TABLE.getStartExpForLevel(GSConfig.RATIO_MIN_REQUIRED_LEVEL));
			try (ResultSet rs = stmt.executeQuery()) {
				rs.next();
				return rs.getInt("count");
			}
		} catch (Exception e) {
			return 0;
		}
	}

	public static List<PlayerAndLegionInfo> getPlayersOnInactiveAccounts(long maxExp, int daysOfAccountInactivity) {
		List<PlayerAndLegionInfo> players = new ArrayList<>();
		//noinspection InconsistentTextBlockIndent
		try (Connection con = DatabaseFactory.getConnection();
				 PreparedStatement stmt = con.prepareStatement("""
					 SELECT p.id, p.name, m.legion_id, m.rank
					 FROM players p
					 LEFT JOIN legion_members m ON p.id = m.player_id
					 WHERE p.exp <= ? AND p.account_id IN (SELECT account_id FROM players GROUP BY account_id HAVING MAX(last_online) < NOW() - INTERVAL ? DAY)
					 """)) {
			stmt.setLong(1, maxExp);
			stmt.setInt(2, daysOfAccountInactivity);
			ResultSet rs = stmt.executeQuery();
			while (rs.next()) {
				String legionRank = rs.getString("rank");
				players.add(new PlayerAndLegionInfo(rs.getInt("id"), rs.getString("name"), rs.getInt("legion_id"), legionRank == null ? null : LegionRank.valueOf(legionRank)));
			}
		} catch (SQLException e) {
			log.error("Couldn't get inactive players", e);
		}
		return players;
	}

	public static void setPlayerLastTransferTime(int playerId, long time) {
		DB.insertUpdate("UPDATE players SET last_transfer_time=? WHERE id=?", new IUStH() {

			@Override
			public void handleInsertUpdate(PreparedStatement stmt) throws SQLException {
				stmt.setLong(1, time);
				stmt.setInt(2, playerId);
				stmt.execute();
			}
		});
	}

	public static int getOldCharacterLevel(int playerObjectId) {
		int oldLevel = 0;
		try (Connection con = DatabaseFactory.getConnection();
				 PreparedStatement stmt = con.prepareStatement("SELECT old_level FROM players WHERE id=?")) {
			stmt.setInt(1, playerObjectId);
			try (ResultSet rs = stmt.executeQuery()) {
				if (rs.next())
					oldLevel = rs.getInt("old_level");
			}
		} catch (Exception e) {
			log.error("Error reading old_level for player: {}", playerObjectId, e);
		}
		return oldLevel;
	}

	public static void storeOldCharacterLevel(int playerObjectId, int level) {
		try (Connection con = DatabaseFactory.getConnection();
				 PreparedStatement stmt = con.prepareStatement("UPDATE players SET old_level=? WHERE id=?")) {
			stmt.setInt(1, level);
			stmt.setInt(2, playerObjectId);
			stmt.execute();
		} catch (Exception e) {
			log.error("Error storing old_level: {} for player: {}", level, playerObjectId, e);
		}
	}

	public record PlayerAndLegionInfo(int playerId, String name, int legionId, LegionRank legionRank) {}
}
