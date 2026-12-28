package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.configs.network.NetworkConfig;
import com.aionemu.gameserver.model.team.legion.LegionMember;
import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * @author Simple
 */
public class SM_LEGION_UPDATE_MEMBER extends SharedServerPacket {

	private final int playerId;
	private final int rankId;
	private final int classId;
	private final int level;
	private final int worldId;
	private final boolean online;
	private final int lastOnline;
	private final int msgId;
	private final String text;

	public SM_LEGION_UPDATE_MEMBER(LegionMember legionMember, int msgId, String text) {
		playerId = legionMember.getObjectId();
		rankId = legionMember.getRank().getRankId();
		classId = legionMember.getPlayerClass().getClassId();
		level = legionMember.getLevel();
		worldId = legionMember.getWorldId();
		online = legionMember.isOnline();
		lastOnline = online ? 0 : legionMember.getLastOnlineEpochSeconds();
		this.msgId = msgId;
		this.text = text;
	}

	public SM_LEGION_UPDATE_MEMBER(LegionMember legionMember) {
		this(legionMember, 0, null);
	}

	@Override
	protected void writeImpl() {
		writeD(playerId);
		writeC(rankId);
		writeC(classId);
		writeC(level);
		writeD(worldId);
		writeC(online ? 1 : 0);
		writeD(lastOnline);
		writeD(NetworkConfig.GAMESERVER_ID); // TODO: add to account model?
		writeD(msgId);
		writeS(text);
	}
}
