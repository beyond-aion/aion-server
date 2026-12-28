package com.aionemu.gameserver.network.aion.serverpackets;

import static com.aionemu.gameserver.network.aion.serverpackets.AbstractPlayerInfoPacket.CHARNAME_MAX_LENGTH;

import com.aionemu.gameserver.model.house.House;
import com.aionemu.gameserver.model.house.HouseRegistry;
import com.aionemu.gameserver.model.team.legion.LegionEmblem;
import com.aionemu.gameserver.model.team.legion.LegionMember;
import com.aionemu.gameserver.model.templates.housing.PartType;
import com.aionemu.gameserver.network.PacketWriteHelper;
import com.aionemu.gameserver.network.aion.AionServerPacket;
import com.aionemu.gameserver.services.LegionService;

import io.netty.buffer.ByteBuf;

/**
 * @author Neon
 */
public final class HouseInfoWriter extends PacketWriteHelper {

	public static final int SIGN_NOTICE_MAX_LENGTH = 64;
	private final House house;
	private final String ownerName;
	private final LegionMember legionMember;
	private final HouseRegistry registry;

	/**
	 * Gets everything here that might have to be loaded from the database, since the packet is written by a network thread, which must not wait.
	 */
	HouseInfoWriter(House house) {
		this.house = house;
		this.ownerName = house.getOwnerName();
		this.legionMember = house.isInactive() || house.getOwnerId() == 0 ? null : LegionService.getInstance().getLegionMember(house.getOwnerId());
		this.registry = house.getRegistry();
	}

	@Override
	public void writeMe(ByteBuf buf) {
		writeD(buf, 0);
		writeD(buf, house.getAddress().getId());
		writeD(buf, house.getOwnerId());
		writeD(buf, house.getBuilding().getType().getId());
		writeC(buf, 1); // unk

		writeD(buf, house.getBuilding().getId());
		writeC(buf, house.getHouseOwnerStates());
		writeC(buf, house.getDoorState().getId());

		AionServerPacket.writeFixedString(buf, ownerName, CHARNAME_MAX_LENGTH);

		writeD(buf, legionMember == null ? 0 : legionMember.getLegion().getLegionId());

		writeC(buf, house.isShowOwnerName() ? 1 : 0);
		// The client can display longer strings, but then decor won't show.
		AionServerPacket.writeFixedString(buf, house.getSignNotice(), SIGN_NOTICE_MAX_LENGTH);

		for (PartType partType : PartType.values()) {
			for (int roomNo = 0; roomNo < partType.getRooms(); roomNo++) {
				Integer decorId = registry.getUsedDecorId(partType, roomNo);
				writeD(buf, decorId == null ? 0 : decorId);
			}
		}
		writeD(buf, 0);
		writeD(buf, 0);
		writeC(buf, 0); // show legion flags near house door: 0 = none, 1 = left, 2 = right (1+2 = both)
		// Emblem and color
		if (legionMember == null || legionMember.getLegion().getLegionEmblem() == null) {
			buf.writeZero(6);
		} else {
			LegionEmblem emblem = legionMember.getLegion().getLegionEmblem();
			writeC(buf, emblem.getEmblemId());
			writeC(buf, emblem.getEmblemType().getValue());
			writeC(buf, emblem.getColor_a());
			writeC(buf, emblem.getColor_r());
			writeC(buf, emblem.getColor_g());
			writeC(buf, emblem.getColor_b());
		}
	}
}
