package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.configs.network.NetworkConfig;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.templates.world.WorldMapTemplate;
import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.AionServerPacket;
import com.aionemu.gameserver.utils.idfactory.IDFactory;

/**
 * Sends login authentication result, server ID mapping tables, and world channel counts.
 * <p>
 * Retail encodes a non-zero {@code serverIndex} into bits 25..30 of every player's object ID so characters from different servers do not collide
 * on Fast-Track / cross-server. We map {@link NetworkConfig#GAMESERVER_ID} to {@code serverIndex 0}, because {@link IDFactory}
 * allocates sequential IDs from 1 without encoding a server index, leaving bits 25..30 as {@code 0} (while IDs stay below {@code 33,554,432}).
 * <p>
 * <b>Mapping tables</b><br>
 * This packet sends two 3-byte-per-entry tables (576 bytes total) mapping 7-bit {@code serverId} ({@code 0..127}) to 6-bit {@code serverIndex}
 * ({@code 0..63}):
 * <ul>
 * <li><b>Forward (128 entries):</b> indexed by {@code serverId}; byte 1 stores {@code serverIndex}.</li>
 * <li><b>Reverse (64 entries):</b> indexed by {@code (objectId >> 25) & 0x3F}; byte 0 stores {@code serverId}.</li>
 * </ul>
 *
 * <p><b>Affected client features</b>
 * <ul>
 * <li>Forward table:
 * <ul>
 * <li>{@code ranking.pak} ({@code RegisterRanking}): replaces bits 25..30 of each XML {@code charId} with {@code serverIndex << 25} before storing
 * speech bubble titles and tooltip descriptions; rendering looks up the player entity's in-game {@code objectId} verbatim.</li>
 * <li>Housing popularity web API ({@code GetHousePopularCount}, {@code GetFriendPopularCount}, {@code VoteHousePopularCount},
 * {@code GetMostPopularHouseList}): stamps {@code serverIndex << 25} onto web {@code charId}s the same way.</li>
 * </ul>
 * </li>
 * <li>Reverse table:
 * <ul>
 * <li>Write Mail recipient dropdown: filters friends to those whose resolved {@code serverId} matches the current server.</li>
 * <li>House decoration help request dialog ({@code dlg_housing_buddy_select}, external housing web API): filters the friend list by the same
 * current-server check.</li>
 * <li>Block List import dialog: resolves the character's origin server name; without a valid mapping it falls back to {@code "Server_0"}.</li>
 * </ul>
 * </li>
 * </ul>
 *
 * @author -Nemesiss-
 */
public class SM_L2AUTH_LOGIN_CHECK extends AionServerPacket {

	private static final byte[] serverIndexById = new byte[128];
	private static final byte[] serverIdByIndex = new byte[64];

	static {
		// retail data
		for (byte i = 1; i <= 60; i++) {
			serverIndexById[i] = i;
			serverIdByIndex[i] = i;
		}
		serverIndexById[66] = 61;
		serverIdByIndex[61] = 66;

		// custom override to fix lookups due to player IDs not carrying the server index in the emulator
		serverIndexById[NetworkConfig.GAMESERVER_ID] = 0;
		serverIdByIndex[0] = (byte) NetworkConfig.GAMESERVER_ID;
	}

	/**
	 * True if client is authed.
	 */
	private final boolean ok;
	private final String accountName;

	public SM_L2AUTH_LOGIN_CHECK(boolean ok, String accountName) {
		this.ok = ok;
		this.accountName = accountName;
	}

	@Override
	protected void writeImpl(AionConnection con) {
		writeD(ok ? 0x00 : 0x01);
		writeC(0); // server ID override (added in 4.7)
		writeC(0); // 1 on Fast-Track Server: makes the client send C_REQUEST_DIRECT_ENTER_WORLD
		writeC(0); // 1 on Fast-Track Server: displays the origin server's name above the minimap and as system message
		writeC(0); // 1 on Fast-Track Server
		for (int serverId = 0; serverId < serverIndexById.length; serverId++) {
			byte serverIndex = serverIndexById[serverId];
			writeC(serverIndex == 0 && serverId != NetworkConfig.GAMESERVER_ID ? 0 : serverId);
			writeC(serverIndex);
			writeC(serverIndex);
		}
		for (int serverIndex = 0; serverIndex < serverIdByIndex.length; serverIndex++) {
			byte serverId = serverIdByIndex[serverIndex];
			writeC(serverId);
			writeC(serverId == 0 ? 0 : serverIndex);
			writeC(serverId == 0 ? 0 : serverIndex);
		}
		writeH(DataManager.WORLD_MAPS_DATA.size());
		for (WorldMapTemplate template : DataManager.WORLD_MAPS_DATA) {
			writeD(template.getMapId());
			writeH(template.isInstance() ? 0 : template.getTwinCount());
		}
		writeS(accountName);
	}
}
