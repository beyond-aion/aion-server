package com.aionemu.gameserver.network;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.util.Random;

import org.junit.jupiter.api.Test;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;

/**
 * Compares the cipher with a byte by byte implementation of the protocol.
 */
public class EncryptionKeyPairTest {

	private static final byte[] STATIC_KEY = "nKO/WctQ0AVLbpzfBkS6NevDYT8ourG5CRlmdjyJ72aswx4EPq1UgZhFMXH?3iI9".getBytes(StandardCharsets.US_ASCII);

	private final Random random = new Random(48);

	@Test
	public void encryptsPacketsOfEachSize() {
		for (int baseKey : new int[] { 0, 1, -1, 0x12345678, Integer.MIN_VALUE, 0xFFFFFF80 }) {
			EncryptionKeyPair keys = new EncryptionKeyPair(baseKey);
			long key = initialKey(baseKey);
			for (int size = 1; size <= 300; size++) {
				byte[] plain = randomBytes(size);
				ByteBuf buf = Unpooled.directBuffer().writeShortLE(size + 2).writeBytes(plain);
				keys.encrypt(buf, 2);
				assertEquals(size + 2, buf.readUnsignedShortLE(), "the size header is not encrypted");
				assertArrayEquals(encrypt(plain, key), ByteBufUtil.getBytes(buf), "size " + size + ", base key " + baseKey);
				buf.release();
				key += size;
			}
		}
	}

	@Test
	public void decryptsPacketsOfEachSize() {
		for (int baseKey : new int[] { 0, 1, -1, 0x12345678, Integer.MIN_VALUE, 0xFFFFFF80 }) {
			EncryptionKeyPair keys = new EncryptionKeyPair(baseKey);
			long key = initialKey(baseKey);
			for (int size = 5; size <= 300; size++) {
				byte[] plain = clientPacket(size);
				ByteBuf buf = Unpooled.directBuffer().writeShortLE(size + 2).writeBytes(encrypt(plain, key));
				buf.skipBytes(2);
				assertTrue(keys.decrypt(buf), "size " + size + ", base key " + baseKey);
				assertArrayEquals(plain, ByteBufUtil.getBytes(buf));
				buf.release();
				key += size;
			}
		}
	}

	@Test
	public void keepsTheClientKeyIfDecryptionFails() {
		EncryptionKeyPair keys = new EncryptionKeyPair(7);
		for (int size = 1; size <= 20; size++)
			assertFalse(keys.decrypt(Unpooled.wrappedBuffer(new byte[size])));
		byte[] plain = clientPacket(30);
		ByteBuf buf = Unpooled.wrappedBuffer(encrypt(plain, initialKey(7)));
		assertTrue(keys.decrypt(buf));
		assertArrayEquals(plain, ByteBufUtil.getBytes(buf));
	}

	private static long initialKey(int baseKey) {
		return baseKey & 0xFFFFFFFFL | 0x87546CA1L << 32;
	}

	private byte[] randomBytes(int size) {
		byte[] bytes = new byte[size];
		random.nextBytes(bytes);
		return bytes;
	}

	private byte[] clientPacket(int size) {
		byte[] packet = randomBytes(size);
		packet[2] = 0x65;
		packet[3] = (byte) ~packet[0];
		packet[4] = (byte) ~packet[1];
		return packet;
	}

	private static byte[] encrypt(byte[] plain, long key) {
		byte[] data = plain.clone();
		for (int i = 0; i < data.length; i++) {
			data[i] ^= (byte) (key >>> (i & 7) * 8);
			if (i > 0)
				data[i] ^= (byte) (STATIC_KEY[i & 63] ^ data[i - 1]);
		}
		return data;
	}
}
