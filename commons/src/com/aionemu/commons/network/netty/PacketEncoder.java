package com.aionemu.commons.network.netty;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.commons.network.packet.BaseServerPacket;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;

/**
 * Lets the connection write and encrypt server packets, including their size header, into one buffer, which is sent on the next flush. In a crowd,
 * a buffer per packet costs more than the packet itself. A packet that can't be written or exceeds the size limit is logged and dropped before it
 * reaches the encryption, so the encryption state stays in sync with the remote side.
 */
class PacketEncoder extends ChannelOutboundHandlerAdapter {

	private static final Logger log = LoggerFactory.getLogger(PacketEncoder.class);
	private static final int MIN_BUFFER_SIZE = 256;
	/**
	 * A buffer that has reached this size is passed on without waiting for the flush, so the channel knows how much data is waiting to be sent.
	 */
	static final int MAX_BUFFER_SIZE = 16 * 1024;

	private final NettyConnection<?, ?> connection;
	private final int maxPacketSize;
	private ByteBuf buffer;
	private int initialBufferSize = MIN_BUFFER_SIZE;

	PacketEncoder(NettyConnection<?, ?> connection, int maxPacketSize) {
		this.connection = connection;
		this.maxPacketSize = maxPacketSize;
	}

	@Override
	public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
		if (!(msg instanceof BaseServerPacket<?> packet)) {
			writeBuffer(ctx, ctx.voidPromise());
			ctx.write(msg, promise);
			return;
		}
		if (buffer == null)
			buffer = ctx.alloc().directBuffer(initialBufferSize);
		encode(packet, buffer);
		if (!promise.isVoid() || buffer.readableBytes() >= MAX_BUFFER_SIZE) // somebody waits for this very packet to be sent, or the buffer is full
			writeBuffer(ctx, promise);
	}

	private void encode(BaseServerPacket<?> packet, ByteBuf out) {
		int start = out.writerIndex();
		try {
			connection.encode(packet, out);
			int size = out.writerIndex() - start;
			if (size > maxPacketSize) {
				log.warn("{} was not sent to {}, because its {} bytes exceed the limit of {} bytes", packet, connection, size, maxPacketSize);
				out.writerIndex(start);
			} else {
				connection.encrypt(out, start);
			}
		} catch (Exception e) {
			log.error("Could not write {} for {}", packet, connection, e);
			out.writerIndex(start);
		}
	}

	@Override
	public void flush(ChannelHandlerContext ctx) {
		writeBuffer(ctx, ctx.voidPromise());
		ctx.flush();
	}

	private void writeBuffer(ChannelHandlerContext ctx, ChannelPromise promise) {
		if (buffer == null)
			return;
		ByteBuf out = buffer;
		buffer = null;
		initialBufferSize = Math.clamp(out.readableBytes() * 5L / 4, MIN_BUFFER_SIZE, MAX_BUFFER_SIZE); // the next one is usually similar
		ctx.write(out, promise);
	}

	@Override
	public void handlerRemoved(ChannelHandlerContext ctx) {
		if (buffer != null) {
			buffer.release();
			buffer = null;
		}
	}
}
