package com.aionemu.gameserver.network.aion.clientpackets;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import org.junit.jupiter.api.Test;

class CM_GROUP_DATA_EXCHANGE_Test {

	@Test
	void acceptsConsistentHeader() {
		assertTrue(CM_GROUP_DATA_EXCHANGE.hasValidDrawingHeader(drawing(16, 61448)));
	}

	@Test
	void acceptsTheLargestUnpackedSize() {
		assertTrue(CM_GROUP_DATA_EXCHANGE.hasValidDrawingHeader(drawing(16, CM_GROUP_DATA_EXCHANGE.MAX_DRAWING_UNPACKED_SIZE)));
	}

	@Test
	void rejectsShortContainer() {
		assertFalse(CM_GROUP_DATA_EXCHANGE.hasValidDrawingHeader(new byte[8]));
	}

	@Test
	void rejectsHeaderWithoutCompressedData() {
		assertFalse(CM_GROUP_DATA_EXCHANGE.hasValidDrawingHeader(drawing(0, 100)));
	}

	@Test
	void rejectsTotalThatDoesNotMatchTheBody() {
		byte[] data = drawing(16, 100);
		ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).putInt(1, data.length); // one byte more than the body holds
		assertFalse(CM_GROUP_DATA_EXCHANGE.hasValidDrawingHeader(data));
	}

	@Test
	void rejectsZeroUnpackedSize() {
		assertFalse(CM_GROUP_DATA_EXCHANGE.hasValidDrawingHeader(drawing(16, 0)));
	}

	@Test
	void rejectsUnpackedSizeAboveTheCeiling() {
		assertFalse(CM_GROUP_DATA_EXCHANGE.hasValidDrawingHeader(drawing(16, CM_GROUP_DATA_EXCHANGE.MAX_DRAWING_UNPACKED_SIZE + 1)));
	}

	@Test
	void rejectsNegativeUnpackedSize() {
		assertFalse(CM_GROUP_DATA_EXCHANGE.hasValidDrawingHeader(drawing(16, 0xFFFFFFFF)));
	}

	private static byte[] drawing(int compressedSize, int unpackedSize) {
		return ByteBuffer.allocate(9 + compressedSize).order(ByteOrder.LITTLE_ENDIAN)
			.put((byte) 1).putInt(8 + compressedSize).putInt(unpackedSize).array();
	}
}
