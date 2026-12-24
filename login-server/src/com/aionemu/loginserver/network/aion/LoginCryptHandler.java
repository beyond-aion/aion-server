package com.aionemu.loginserver.network.aion;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.loginserver.network.ncrypt.CryptEngine;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;

/**
 * Decrypts the packets of an Aion game client and verifies their checksum. Runs on the I/O thread of the channel only, so the encryption state
 * needs no synchronization.
 */
class LoginCryptHandler extends ChannelInboundHandlerAdapter {

	private static final Logger log = LoggerFactory.getLogger(LoginCryptHandler.class);

	private final LoginConnection connection;
	private final CryptEngine cryptEngine;

	LoginCryptHandler(LoginConnection connection, CryptEngine cryptEngine) {
		this.connection = connection;
		this.cryptEngine = cryptEngine;
	}

	@Override
	public void channelRead(ChannelHandlerContext ctx, Object msg) {
		ByteBuf frame = (ByteBuf) msg;
		if (!cryptEngine.decrypt(frame, frame.readerIndex(), frame.readableBytes())) {
			frame.release();
			log.warn("Wrong checksum from {}", connection);
			ctx.close();
			return;
		}
		frame.writerIndex(frame.writerIndex() - 8); // the checksum word and the unused word after it
		ctx.fireChannelRead(frame);
	}
}
