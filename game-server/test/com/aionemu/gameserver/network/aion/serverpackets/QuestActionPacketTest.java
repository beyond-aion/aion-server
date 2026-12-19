package com.aionemu.gameserver.network.aion.serverpackets;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HexFormat;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;

class QuestActionPacketTest {

	private static final int QUEST_ID = 0x1234;

	@Test
	void writesQuestStateAndJournalSelection() {
		QuestState quest = new QuestState(QUEST_ID, QuestStatus.START);
		quest.setQuestVar(0x89543210);
		assertBody(SM_QUEST_ACTION.add(quest), "01 34120000 0300 10325489 0000 00");
		assertBody(SM_QUEST_ACTION.add(quest, true), "01 34120000 0300 10325489 0000 01");
		assertBody(SM_QUEST_ACTION.update(quest), "02 34120000 0300 10325489 0000");
		quest.chooseReward(1);
		assertBody(SM_QUEST_ACTION.update(quest), "02 34120000 0300 10325489 0200");
		assertBody(SM_QUEST_ACTION.abandon(quest.getQuestId()), "03 34120000 00000000");
		assertBody(SM_QUEST_ACTION.abandon(quest.getQuestId(), SM_QUEST_ACTION.AbandonReason.REMOVED_BY_QUEST), "03 34120000 01000000");
	}

	@Test
	void writesInstanceTimerWithItsOwnIdAndStyle() {
		assertBody(SM_QUEST_ACTION.questTimer(QUEST_ID, 900), "04 34120000 84030000 01");
		assertBody(SM_QUEST_ACTION.questTimer(QUEST_ID, 0), "04 34120000 00000000 01");
		assertBody(SM_QUEST_ACTION.instanceTimer(7, 900), "04 07000080 84030000 05");
		assertBody(SM_QUEST_ACTION.instanceTimer(7, 0, SM_QUEST_ACTION.TimerStyle.INSTANCE_BOSS), "04 07000080 00000000 03");
	}

	@Test
	void writesShareAndFactionActionsAsDwordsForClient48() {
		assertBody(SM_QUEST_ACTION.shareOffer(QUEST_ID, 0x12345678, false), "05 34120000 78563412 00000000");
		assertBody(SM_QUEST_ACTION.shareOffer(QUEST_ID, 0x12345678, true), "05 34120000 78563412 01000000");
		assertBody(SM_QUEST_ACTION.npcFactionQuestOffered(QUEST_ID), "06 34120000 01000000");
		assertBody(SM_QUEST_ACTION.npcFactionQuestRemoved(QUEST_ID), "06 34120000 02000000");
	}

	private static void assertBody(SM_QUEST_ACTION packet, String expected) {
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
