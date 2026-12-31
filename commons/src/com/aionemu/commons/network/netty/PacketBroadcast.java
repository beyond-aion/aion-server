package com.aionemu.commons.network.netty;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;

import com.aionemu.commons.network.packet.BaseServerPacket;

import io.netty.channel.EventLoop;

/**
 * Sends a packet to many connections with one task per I/O thread, where {@link NettyConnection#sendPacket} needs one per connection. Each
 * connection receives the packet in the same order relative to other packets as if it was sent with that method.
 */
public class PacketBroadcast<P extends BaseServerPacket<?>> {

	private final P packet;
	private final List<Receivers<P>> receiversByEventLoop = new ArrayList<>();

	public PacketBroadcast(P packet) {
		this.packet = packet;
	}

	public void add(NettyConnection<P, ?> connection) {
		EventLoop eventLoop = connection.getChannel().eventLoop();
		for (Receivers<P> receivers : receiversByEventLoop) { // faster than a map for the few I/O threads there are
			if (receivers.eventLoop == eventLoop) {
				receivers.connections.add(connection);
				return;
			}
		}
		Receivers<P> receivers = new Receivers<>(packet, eventLoop, new ArrayList<>());
		receivers.connections.add(connection);
		receiversByEventLoop.add(receivers);
	}

	public boolean isEmpty() {
		return receiversByEventLoop.isEmpty();
	}

	/**
	 * Sends the packet to all added connections, unless they are being closed.
	 */
	public void send() {
		if (isEmpty() || !NettyConnection.prepare(packet))
			return;
		for (Receivers<P> receivers : receiversByEventLoop) {
			if (receivers.eventLoop.inEventLoop()) {
				receivers.run();
			} else {
				try {
					receivers.eventLoop.execute(receivers);
				} catch (RejectedExecutionException e) {
					if (!receivers.eventLoop.isShuttingDown())
						throw e;
					// the connections are closed already
				}
			}
		}
	}

	private record Receivers<P extends BaseServerPacket<?>>(P packet, EventLoop eventLoop, List<NettyConnection<P, ?>> connections)
		implements Runnable {

		@Override
		public void run() {
			for (NettyConnection<P, ?> connection : connections)
				connection.sendPacket(packet);
		}
	}
}
