package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.configs.network.NetworkConfig;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.team.legion.LegionRank;
import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * @author Simple
 */
public class SM_LEGION_ADD_MEMBER extends SharedServerPacket {

	private final int playerId;
	private final String name;
	private final int rankId;
	private final int classId;
	private final int level;
	private final int mapId;
	private final boolean isMember;
	private final int msgId;
	private final String text;

	public SM_LEGION_ADD_MEMBER(Player player, LegionRank rank, boolean isMember, int msgId, String text) {
		playerId = player.getObjectId();
		name = player.getName();
		rankId = rank.getRankId();
		classId = player.getCommonData().getPlayerClass().getClassId();
		level = player.getLevel();
		mapId = player.getPosition().getMapId();
		this.isMember = isMember;
		this.msgId = msgId;
		this.text = text;
	}

	@Override
	protected void writeImpl() {
		writeD(playerId);
		writeS(name);
		writeC(rankId);
		writeC(isMember ? 0x01 : 0x00);// is New Member?
		writeC(classId);
		writeC(level);
		writeD(mapId);
		writeD(NetworkConfig.GAMESERVER_ID); // TODO: add to account model?
		writeD(msgId);
		writeS(text);
	}
}
