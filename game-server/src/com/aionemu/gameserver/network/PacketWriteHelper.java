package com.aionemu.gameserver.network;

import com.aionemu.gameserver.network.aion.AionServerPacket;

import io.netty.buffer.ByteBuf;

/**
 * @author -Nemesiss-
 */
public abstract class PacketWriteHelper {

	protected abstract void writeMe(ByteBuf buf);

	/**
	 * Write int to buffer.
	 */
	protected static void writeD(ByteBuf buf, int value) {
		buf.writeIntLE(value);
	}

	/**
	 * Write short to buffer.
	 */
	protected static void writeH(ByteBuf buf, int value) {
		buf.writeShortLE(value);
	}

	/**
	 * Write byte to buffer.
	 */
	protected static void writeC(ByteBuf buf, int value) {
		buf.writeByte(value);
	}

	/**
	 * Write double to buffer.
	 */
	protected static void writeDF(ByteBuf buf, double value) {
		buf.writeDoubleLE(value);
	}

	/**
	 * Write float to buffer.
	 */
	protected static void writeF(ByteBuf buf, float value) {
		buf.writeFloatLE(value);
	}

	/**
	 * Write long to buffer.
	 */
	protected static void writeQ(ByteBuf buf, long value) {
		buf.writeLongLE(value);
	}

	/**
	 * Write String to buffer
	 */
	protected static void writeS(ByteBuf buf, String text) {
		if (text != null) {
			int len = text.length();
			for (int i = 0; i < len; i++)
				buf.writeShortLE(text.charAt(i));
		}
		buf.writeShortLE(0);
	}

	/**
	 * Write String to buffer
	 */
	protected static void writeS(ByteBuf buf, String text, int size) {
		if (text == null) {
			buf.writeZero(size);
		} else {
			int len = text.length();
			for (int i = 0; i < len; i++)
				buf.writeShortLE(text.charAt(i));
			buf.writeZero(size - (len * 2));
		}
	}

	/**
	 * Write string to buffer with a fixed length. Characters exceeding fixedLength will be truncated. Missing ones will be zero-padded.
	 * The number of written bytes to the buffer is fixedLength * 2 + 2. The additional two bytes are the terminating (zero) char which the client
	 * always requires. One could actually populate that last char normally and it would be displayed on client side, but then following data may get
	 * corrupted.
	 */
	public static void writeFixedString(ByteBuf buf, String text, int fixedLength) {
		if (text == null || text.isEmpty()) {
			buf.writeZero((fixedLength + 1) * 2);
		} else {
			for (int i = 0; i < fixedLength; i++)
				buf.writeShortLE(i < text.length() ? text.charAt(i) : 0);
			buf.writeShortLE(0);
		}
	}

	/**
	 * Write byte array to buffer.
	 */
	protected static void writeB(ByteBuf buf, byte[] data) {
		buf.writeBytes(data);
	}

	/**
	 * Skip specified amount of bytes
	 */
	protected static void skip(ByteBuf buf, int bytes) {
		buf.writeZero(bytes);
	}

	/**
	 * @see AionServerPacket#writeDyeInfo(Integer rgb)
	 */
	protected static void writeDyeInfo(ByteBuf buf, Integer rgb) {
		if (rgb == null) {
			skip(buf, 4);
		} else {
			writeC(buf, 1); // dye status (1 = dyed, 0 = not dyed)
			writeC(buf, (rgb & 0xFF0000) >> 16); // r
			writeC(buf, (rgb & 0xFF00) >> 8); // g
			writeC(buf, rgb & 0xFF); // b
		}
	}
}
