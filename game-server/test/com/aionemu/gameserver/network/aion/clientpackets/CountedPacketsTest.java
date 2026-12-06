package com.aionemu.gameserver.network.aion.clientpackets;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.network.aion.AionClientPacketFactory;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

/**
 * The bodies are laid out the way the client writes them: a count, then that many entries.
 */
public class CountedPacketsTest {

	@BeforeAll
	public static void registerPackets() throws ClassNotFoundException {
		Class.forName(AionClientPacketFactory.class.getName()); // registers the opcodes
	}

	private static boolean read(AionClientPacket packet, int count, int entries, int entrySize, int headerSize) {
		ByteBuf body = Unpooled.buffer();
		body.writeZero(headerSize);
		body.writeShortLE(count);
		body.writeZero(entries * entrySize);
		return packet.read(body);
	}

	@Test
	public void readsPrivateStoreItems() {
		assertTrue(read(new CM_PRIVATE_STORE(), 0, 0, 18, 0));
		assertTrue(read(new CM_PRIVATE_STORE(), 10, 10, 18, 0));
		assertFalse(read(new CM_PRIVATE_STORE(), 11, 10, 18, 0));
		assertFalse(read(new CM_PRIVATE_STORE(), 0xFFFF, 0, 18, 0));
	}

	@Test
	public void readsMailIdsToDelete() {
		assertTrue(read(new CM_DELETE_MAIL(), 100, 100, 5, 0));
		assertFalse(read(new CM_DELETE_MAIL(), 101, 100, 5, 0));
	}

	@Test
	public void readsBrokerSearchIds() {
		assertTrue(read(new CM_BROKER_SEARCH(), 5000, 5000, 4, 9));
		assertFalse(read(new CM_BROKER_SEARCH(), 5001, 5000, 4, 9));
	}
}
