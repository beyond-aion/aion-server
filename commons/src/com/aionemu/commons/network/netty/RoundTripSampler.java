package com.aionemu.commons.network.netty;

import io.netty.channel.Channel;
import io.netty.channel.ChannelException;
import io.netty.channel.epoll.EpollSocketChannel;
import io.netty.channel.epoll.EpollTcpInfo;
import io.netty.channel.uring.IoUringSocketChannel;
import io.netty.channel.uring.IoUringTcpInfo;

/**
 * Reads the kernel's round trip estimate of a TCP connection. Only the epoll and io_uring transports expose it, NIO has no way to ask.
 * <p>
 * The estimate is the smoothed round trip time the kernel keeps for retransmissions, built from the acknowledgements of the data this side sent.
 * It runs a little above the network's own round trip when the remote side delays its acknowledgements, never below it.
 */
abstract sealed class RoundTripSampler {

	/**
	 * @return A sampler for the channel, or null if its transport cannot measure the round trip time
	 */
	static RoundTripSampler of(Channel channel) {
		if (channel instanceof EpollSocketChannel epollChannel)
			return new Epoll(epollChannel);
		if (channel instanceof IoUringSocketChannel ioUringChannel)
			return new IoUring(ioUringChannel);
		return null;
	}

	/**
	 * Must be called on the channel's event loop, which owns the socket.
	 *
	 * @return The smoothed round trip time in microseconds in the upper half and its mean deviation in the lower half, or -1 if the socket is
	 *         closed
	 */
	final long sample() {
		try {
			return read();
		} catch (ChannelException e) { // the socket was closed
			return -1;
		}
	}

	protected abstract long read();

	static long pack(long roundTripMicros, long deviationMicros) {
		return Math.min(roundTripMicros, Integer.MAX_VALUE) << 32 | Math.min(deviationMicros, Integer.MAX_VALUE);
	}

	private static final class Epoll extends RoundTripSampler {

		private final EpollSocketChannel channel;
		private final EpollTcpInfo info = new EpollTcpInfo();

		Epoll(EpollSocketChannel channel) {
			this.channel = channel;
		}

		@Override
		protected long read() {
			channel.tcpInfo(info);
			return pack(info.rtt(), info.rttvar());
		}
	}

	private static final class IoUring extends RoundTripSampler {

		private final IoUringSocketChannel channel;
		private final IoUringTcpInfo info = new IoUringTcpInfo();

		IoUring(IoUringSocketChannel channel) {
			this.channel = channel;
		}

		@Override
		protected long read() {
			channel.tcpInfo(info);
			return pack(info.rtt(), info.rttvar());
		}
	}
}
