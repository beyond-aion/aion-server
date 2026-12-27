package com.aionemu.gameserver.network.aion.serverpackets;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.stats.container.CreatureLifeStats;
import com.aionemu.gameserver.model.templates.npc.NpcTemplate;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ATTACK_STATUS.TYPE;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

class AttackStatusPacketTest {

	@Test
	void damageIsNegativeAndRingRecoveryIsPositive() {
		Creature target = new Creature(123, null, null, new NpcTemplate(), null) {

			@Override
			public byte getLevel() {
				return 1;
			}
		};
		target.setLifeStats(new CreatureLifeStats<>(target) {

			@Override
			public int getMaxHp() {
				return 100;
			}

			@Override
			public int getMaxMp() {
				return 100;
			}
		});

		assertChange(target, TYPE.DAMAGE, 7, -7);
		assertChange(target, TYPE.PROVOKED_HIT, 7, -7);
		assertChange(target, TYPE.FP_DAMAGE_INSTANT, 24, -7);
		assertChange(target, TYPE.DELAYED_FP_DAMAGE, 28, -7);
		assertChange(target, TYPE.FP_RINGS, 24, 7);
	}

	private static void assertChange(Creature target, TYPE type, int expectedType, int expectedValue) {
		SM_ATTACK_STATUS packet = new SM_ATTACK_STATUS(target, type, 0, 7);
		ByteBuf buffer = Unpooled.buffer(21);
		try {
			packet.write(null, buffer);
			assertEquals(buffer.readableBytes(), buffer.readUnsignedShortLE());
			buffer.skipBytes(5); // encoded opcode, static byte, inverted opcode

			assertEquals(target.getObjectId(), buffer.readIntLE());
			assertEquals(expectedValue, buffer.readIntLE());
			assertEquals(expectedType, buffer.readUnsignedByte());
			assertEquals(100, buffer.readUnsignedByte());
		} finally {
			buffer.release();
		}
	}
}
