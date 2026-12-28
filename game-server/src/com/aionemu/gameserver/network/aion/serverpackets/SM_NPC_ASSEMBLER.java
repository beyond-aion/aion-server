package com.aionemu.gameserver.network.aion.serverpackets;

import java.util.List;

import com.aionemu.gameserver.model.assemblednpc.AssembledNpc;
import com.aionemu.gameserver.model.assemblednpc.AssembledNpcPart;
import com.aionemu.gameserver.network.aion.SharedServerPacket;

/**
 * @author xTz
 */
public class SM_NPC_ASSEMBLER extends SharedServerPacket {

	private final List<AssembledNpcPart> parts;
	private final int routeId;
	private final long timeOnMap;

	public SM_NPC_ASSEMBLER(AssembledNpc assembledNpc) {
		parts = assembledNpc == null ? List.of() : List.copyOf(assembledNpc.getAssembledParts());
		routeId = assembledNpc == null ? 0 : assembledNpc.getRouteId();
		timeOnMap = assembledNpc == null ? 0 : assembledNpc.getTimeOnMap();
	}

	@Override
	protected void writeImpl() {
		writeD(parts.size());
		for (AssembledNpcPart part : parts) {
			writeD(routeId);
			writeD(part.getObject());
			writeD(part.getNpcId());
			writeD(part.getStaticId());
			writeQ(timeOnMap);
		}
	}
}
