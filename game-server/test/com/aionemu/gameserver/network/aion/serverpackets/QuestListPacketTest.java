package com.aionemu.gameserver.network.aion.serverpackets;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.network.aion.AionServerPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_QUEST_LIST.ListOwner;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;

class QuestListPacketTest {

	@Test
	void writesWorkingQuestsWithHeaderAndBranch() {
		QuestState quest = new QuestState(0x1234, QuestStatus.START);
		quest.setQuestVar(0x89543210);
		assertBody(new SM_QUEST_LIST(List.of(quest)), "01 00 FFFF 34120000 03 10325489 00");
		assertBody(new SM_QUEST_LIST(ListOwner.INSPECTED_PLAYER, 1, false, List.of(quest)), "00 01 0100 34120000 03 10325489 00");
		quest.setBranch(2);
		assertBody(new SM_QUEST_LIST(List.of(quest)), "01 00 FFFF 34120000 03 10325489 02");
	}

	@Test
	void writesBothCompletionCountsWithoutWrapping() {
		QuestState quest = new QuestState(0x1234, QuestStatus.COMPLETE);
		quest.setCompleteCount(256);
		assertBody(new SM_QUEST_COMPLETED_LIST(ListOwner.INSPECTED_PLAYER, 0, true, List.of(quest)), "00 00 FFFF 34120000 FF FF");
		quest.setCompleteCountAtReset(255);
		assertBody(new SM_QUEST_COMPLETED_LIST(ListOwner.SELF, 0, true, List.of(quest)), "01 00 FFFF 34120000 FF 01");
	}

	@Test
	void writesNearbyQuestsWithTheNotYetAvailableBit() {
		Map<Integer, Integer> quests = new LinkedHashMap<>();
		quests.put(0x1234, 0);
		quests.put(0x5678, 1);
		assertBody(new SM_NEARBY_QUESTS(quests), "00 FEFF 34120000 78560200");
		assertBody(new SM_NEARBY_QUESTS(2, false, quests), "02 0200 34120000 78560200");
	}

	@Test
	void writesQuestsWhoseRepeatLimitWasReset() {
		assertBody(new SM_QUEST_REPEAT(List.of(0x1234, 0x5678)), "0200 34120000 78560000");
	}

	private static void assertBody(AionServerPacket packet, String expected) {
		ByteBuf buffer = Unpooled.buffer();
		try {
			packet.write(null, buffer);
			assertEquals(buffer.readableBytes(), buffer.readUnsignedShortLE());
			buffer.skipBytes(5); // encoded opcode, static byte, inverted opcode
			assertArrayEquals(HexFormat.of().parseHex(expected.replace(" ", "")), ByteBufUtil.getBytes(buffer));
		} finally {
			buffer.release();
		}
	}
}
