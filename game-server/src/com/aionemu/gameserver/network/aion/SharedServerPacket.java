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
	 * Writes the packet, unless it was written already. Without calling this, the first I/O thread that sends the packet does it.
	 */
	public final byte[] getData() {
		byte[] data = this.data;
		if (data == null) {
			synchronized (this) {
				data = this.data;
				if (data == null) {
					ByteBuf buffer = Unpooled.buffer();
					super.write(null, buffer);
					this.data = data = ByteBufUtil.getBytes(buffer);
				}
			}
		}
		return data;
	}

	@Override
	public final void write(AionConnection con, ByteBuf buffer) {
		buffer.writeBytes(getData());
	}

	@Override
	protected final void writeImpl(AionConnection con) {
		writeImpl();
	}

	protected abstract void writeImpl();
}
