package com.aionemu.gameserver.network;

import java.nio.charset.StandardCharsets;

import io.netty.buffer.ByteBuf;

/**
 * Each encrypted byte is the plain byte xored with the encrypted byte before it, the connection key (8 bytes, repeating) and the static key
 * (64 bytes, repeating). The first byte of a packet is only xored with the connection key. Eight bytes are processed at once, since this runs
 * for each packet of each client.
 *
 * @author cura
 */
public class EncryptionKeyPair {

	private static final byte[] STATIC_KEY = "nKO/WctQ0AVLbpzfBkS6NevDYT8ourG5CRlmdjyJ72aswx4EPq1UgZhFMXH?3iI9".getBytes(StandardCharsets.US_ASCII);

	/**
	 * The static key as little endian values
	 */
	private static final long[] STATIC_KEY_LONGS = new long[STATIC_KEY.length / Long.BYTES];

	static {
		for (int i = 0; i < STATIC_KEY.length; i++)
			STATIC_KEY_LONGS[i / Long.BYTES] |= (long) STATIC_KEY[i] << i * Byte.SIZE;
	}

	/**
	 * Third byte of client packet must be equal to this
	 */
	private static final byte STATIC_CLIENT_PACKET_CODE = 0x65;

	/**
	 * Base key used to generate client/server keys
	 */
	private final int baseKey;

	/**
	 * Keys as little endian values, which grow by the size of each packet
	 */
	private long serverKey, clientKey;

	/**
	 * Initializes client/server encryption keys based on baseKey
	 * 
	 * @param baseKey
	 *          random integer
	 */
	public EncryptionKeyPair(int baseKey) {
		this.baseKey = baseKey;
		this.serverKey = this.clientKey = 0x87546CA1L << 32 | Integer.toUnsignedLong(baseKey);
	}

	/**
	 * @return the baseKey used to generate the key pair
	 */
	public int getBaseKey() {
		return baseKey;
	}

	@Override
	public String toString() {
		return "{client:0x" + Long.toHexString(clientKey) + ",server:0x" + Long.toHexString(serverKey) + ",base:0x" + Integer.toHexString(baseKey) + "}";
	}

	/**
	 * Check if packet was correctly decoded, also check if packet was correctly coded by aion client
	 */
	private boolean validateClientPacket(ByteBuf buf) {
		int start = buf.readerIndex();
		// op + static code + op == 5 bytes
		return buf.readableBytes() >= 5 && buf.getShortLE(start) == ~buf.getShortLE(start + 3)
			&& buf.getByte(start + 2) == STATIC_CLIENT_PACKET_CODE;
	}

	/**
	 * Decrypt the client packet data between the buffer's reader and writer index. If decryption is successful, update client key
	 * 
	 * @return true if decryption was successful
	 */
	public boolean decrypt(ByteBuf buf) {
		final int start = buf.readerIndex();
		final int size = buf.readableBytes();
		final long key = clientKey;
		long prev = STATIC_KEY[0]; // cancels out the static key, which doesn't apply to the first byte

		int i = 0;
		for (; i <= size - Long.BYTES; i += Long.BYTES) {
			long encrypted = buf.getLongLE(start + i);
			buf.setLongLE(start + i, encrypted ^ encrypted << Byte.SIZE ^ prev ^ key ^ STATIC_KEY_LONGS[i >> 3 & 7]);
			prev = encrypted >>> 56;
		}
		for (; i < size; i++) {
			byte encrypted = buf.getByte(start + i);
			buf.setByte(start + i, (int) (encrypted ^ prev ^ key >>> i * Byte.SIZE ^ STATIC_KEY[i & 63]));
			prev = encrypted;
		}

		if (!validateClientPacket(buf))
			return false;
		clientKey = key + size;
		return true;
	}

	/**
	 * Encrypt the server packet data from the buffer's index (inclusive) to its writer index
	 */
	public void encrypt(ByteBuf buf, int index) {
		final int size = buf.writerIndex() - index;
		final long key = serverKey;
		long prev = STATIC_KEY[0]; // cancels out the static key, which doesn't apply to the first byte

		int i = 0;
		for (; i <= size - Long.BYTES; i += Long.BYTES) {
			long value = buf.getLongLE(index + i) ^ prev ^ key ^ STATIC_KEY_LONGS[i >> 3 & 7];
			// xor each byte with all bytes before it
			value ^= value << 8;
			value ^= value << 16;
			value ^= value << 32;
			buf.setLongLE(index + i, value);
			prev = value >>> 56;
		}
		for (; i < size; i++) {
			prev ^= buf.getByte(index + i) ^ key >>> i * Byte.SIZE ^ STATIC_KEY[i & 63];
			buf.setByte(index + i, (int) prev);
		}

		serverKey = key + size;
	}
}
