package com.aionemu.gameserver.network.aion.clientpackets;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

import com.aionemu.gameserver.model.ClientBroadcastType;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_GROUP_DATA_EXCHANGE;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.audit.AuditLogger;

/**
 * @author xTz
 */
public class CM_GROUP_DATA_EXCHANGE extends AionClientPacket {

	private static final int MAX_PAYLOAD_SIZE = 6144;
	private static final byte DRAWING_TAG = 1;
	// The client allocates before inflating. Typical drawings need only a few KiB.
	static final int MAX_DRAWING_UNPACKED_SIZE = 0x10000;

	private ClientBroadcastType broadcastType;
	private TeamScope teamScope;
	private byte teamTag;
	private int declaredPayloadSize;
	private byte[] payload;

	@Override
	protected void readImpl() {
		broadcastType = ClientBroadcastType.getById(readUC());
		if (broadcastType == ClientBroadcastType.TEAM) {
			teamScope = TeamScope.getById(readC());
			teamTag = readC();
		}
		declaredPayloadSize = readD();
		if (declaredPayloadSize >= 0 && declaredPayloadSize <= MAX_PAYLOAD_SIZE && declaredPayloadSize <= getRemainingBytes())
			payload = readB(declaredPayloadSize);
	}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();
		if (player == null)
			return;
		if (payload == null) {
			AuditLogger.log(player, "sent client broadcast data of " + declaredPayloadSize + " bytes (type " + broadcastType + ")");
			return;
		}
		if (payload.length == 0 || broadcastType == null)
			return;

		if (broadcastType != ClientBroadcastType.TEAM) {
			broadcastOnHouseLand(player);
			return;
		}
		List<Player> players = switch (teamScope) {
			case null -> null;
			case GROUP -> player.isInGroup() ? player.getPlayerGroup().getOnlineMembers() : null;
			case ALLIANCE -> player.isInAlliance() ? player.getPlayerAlliance().getOnlineMembers() : null;
			case LEAGUE -> player.isInLeague() ? player.getPlayerAlliance().getLeague().getOnlineMembers() : null;
		};
		if (players == null || players.isEmpty())
			return;
		if (teamTag == DRAWING_TAG && !hasValidDrawingHeader(payload)) {
			AuditLogger.log(player, "sent a malformed team drawing (" + payload.length + " bytes)");
			return;
		}
		SM_GROUP_DATA_EXCHANGE packet = new SM_GROUP_DATA_EXCHANGE(teamTag, payload);
		for (Player member : players) {
			if (!member.equals(player))
				PacketSendUtility.sendPacket(member, packet);
		}
	}

	// House interiors have no separate zone, so all house broadcasts reach the whole land.
	private void broadcastOnHouseLand(Player player) {
		player.getPosition().getMapRegion().findZones(player).stream().map(zone -> zone.getZoneTemplate().getName())
			.filter(name -> name.startsWith("HOUSE_")).findFirst()
			.ifPresent(land ->
				PacketSendUtility.broadcastPacket(player, new SM_GROUP_DATA_EXCHANGE(payload), true, other -> other.isInsideZone(land)));
	}

	static boolean hasValidDrawingHeader(byte[] payload) {
		if (payload.length <= 9)
			return false;
		// [subtype:1][total:4][unpacked size:4][zlib]. The total excludes the subtype.
		ByteBuffer header = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN);
		int totalSize = header.getInt(1);
		int unpackedSize = header.getInt(5);
		return totalSize == payload.length - 1 && unpackedSize > 0 && unpackedSize <= MAX_DRAWING_UNPACKED_SIZE;
	}

	private enum TeamScope {
		GROUP, ALLIANCE, LEAGUE;

		static TeamScope getById(byte id) {
			return switch (id) {
				case 0 -> GROUP;
				case 1 -> ALLIANCE;
				case 2 -> LEAGUE;
				default -> null;
			};
		}
	}
}
