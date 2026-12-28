package com.aionemu.gameserver.network.aion;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;

/**
 * Server packet with the same content for every receiver. It is written only once, no matter how many players it is sent to, and every receiver
 * gets a copy of that data. The connection is deliberately not available to {@link #writeImpl()}.
 */
public abstract class SharedServerPacket extends AionServerPacket {

	private volatile byte[] data;

	/**
	 * Captures the packet on the sending thread before any receiver can queue it.
	 */
	public final void prepare() {
		if (data == null)
			encode();
	}

	private synchronized void encode() {
		if (data != null)
			return;
		ByteBuf buffer = Unpooled.buffer();
		try {
			super.write(null, buffer);
			data = ByteBufUtil.getBytes(buffer);
		} finally {
			buffer.release();
		}
	}

	@Override
	public final void write(AionConnection con, ByteBuf buffer) {
		prepare();
		buffer.writeBytes(data);
	}

	@Override
	protected final void writeImpl(AionConnection con) {
		writeImpl();
	}

	protected abstract void writeImpl();
}
