package com.aionemu.gameserver.network.aion.serverpackets;

import java.util.List;
import java.util.Objects;

import com.aionemu.gameserver.model.PlayerClass;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.team.alliance.PlayerAlliance;
import com.aionemu.gameserver.model.team.group.PlayerGroup;
import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.AionServerPacket;

/**
 * @author ginho1, Cheatkiller, Neon
 */
public class SM_CHAT_WINDOW extends AionServerPacket {

	private final Player target;
	private final boolean isGroup;

	public SM_CHAT_WINDOW(Player target, boolean isGroup) {
		this.target = Objects.requireNonNull(target);
		this.isGroup = isGroup;
	}

	@Override
	protected void writeImpl(AionConnection con) {
		if (isGroup) {
			switch (target.getCurrentTeam()) {
				case PlayerGroup group -> {
					writeC(2); // group
					writeS(target.getName(true));
					writeD(group.getTeamId());
					writeS(group.getLeaderObject().getName(true));
					List<Player> members = group.getMembers();
					for (int i = 0; i < 6; i++)
						writeC(i < members.size() ? members.get(i).getLevel() : 0);
					for (int i = 0; i < 6; i++)
						writeC(i < members.size() ? members.get(i).getPlayerClass().getClassId() : 0);
				}
				case PlayerAlliance alliance -> {
					writeC(3); // alliance
					writeS(target.getName(true));
					writeD(alliance.getTeamId());
					writeS(alliance.getLeaderObject().getName(true));
					List<Player> members = alliance.getMembers();
					List<String> viceCaptains = members.stream().filter(alliance::isViceCaptain).map(p -> p.getName(true)).toList();
					for (int i = 0; i < 4; i++)
						writeS(i < viceCaptains.size() ? viceCaptains.get(i) : "");
					writeC(members.size());
					writeH(alliance.getMinExpPlayerLevel());
					writeH(alliance.getMaxExpPlayerLevel());
					short[] counts = new short[PlayerClass.values().length];
					for (Player member : members)
						counts[member.getPlayerClass().getClassId()]++;
					for (short count : counts)
						writeH(count);
				}
				case null, default -> {
					writeC(4); // no group or member is offline
					writeS(target.getName(true));
					writeD(0); // groupId
					writeC(target.getPlayerClass().getClassId()); // 17 for an offline member
					writeH(target.getLevel()); // 0 for an offline member
				}
			}
		} else {
			writeC(1);
			writeS(target.getName(true));
			writeS(target.getLegion() != null ? target.getLegion().getName() : "");
			writeC(target.getLevel());
			writeH(target.getPlayerClass().getClassId());
			writeS(target.getCommonData().getNote());
			writeD(1); // 1 = normal, 2 = newbie, 3 = returning, 4+ = vip
			writeC(target.getAccount().getMembership()); // vip level
		}
	}
}
