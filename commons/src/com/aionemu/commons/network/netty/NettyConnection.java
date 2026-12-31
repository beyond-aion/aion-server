package com.aionemu.commons.network.netty;

import java.net.InetSocketAddress;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.commons.network.packet.BaseClientPacket;
import com.aionemu.commons.network.packet.BaseServerPacket;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelFutureListener;
import io.netty.util.concurrent.Future;
import io.netty.util.concurrent.GlobalEventExecutor;

/**
 * Connection on top of a Netty channel. Received packets are executed on the connection's packet executor, outside the I/O threads: one after
 * another if the executor runs one task at a time (a Netty {@code EventExecutor} or a {@link com.aionemu.commons.utils.concurrent.SequentialExecutor}),
 * concurrently if it is a thread pool. In both cases {@link #onDisconnect()} runs after the last of them.
 */
public abstract class NettyConnection<P extends BaseServerPacket<?>, S extends Enum<S>> {

	private static final Logger log = LoggerFactory.getLogger(NettyConnection.class);

	/**
	 * Time a closing connection gets to send its remaining data, before it is closed anyway.
	 */
	private static final long CLOSE_TIMEOUT_MILLIS = 2000;

	/**
	 * How often the round trip time is read from the kernel at most, per connection.
	 */
	private static final long ROUND_TRIP_SAMPLE_INTERVAL_NANOS = TimeUnit.MILLISECONDS.toNanos(500);

	private final Channel channel;
	private final Executor packetExecutor;
	private volatile S state;
	private volatile InetSocketAddress remoteAddress;
	private final AtomicInteger pendingPackets = new AtomicInteger();
	private final AtomicBoolean closing = new AtomicBoolean();
	/**
	 * Set by the I/O thread once the channel is closed. No packet is queued for execution afterwards.
	 */
	private volatile boolean disconnected;
	private final AtomicBoolean disconnectHandled = new AtomicBoolean();
	private volatile Future<?> disconnectTimeout;
	/**
	 * Owned by the I/O thread, null if the transport cannot measure the round trip time
	 */
	private RoundTripSampler roundTripSampler;
	private long nextRoundTripSampleNanos;
	/**
	 * The last sample of {@link #roundTripSampler}, packed by {@link RoundTripSampler#pack}, or -1 if there is none
	 */
	private volatile long roundTrip = -1;

	protected NettyConnection(Channel channel, Executor packetExecutor, S initialState) {
		this.channel = channel;
		this.packetExecutor = packetExecutor;
		this.state = initialState;
		this.remoteAddress = (InetSocketAddress) channel.remoteAddress(); // null for outgoing connections, until they are established
	}

	public final S getState() {
		return state;
	}

	public void setState(S state) {
		this.state = state;
	}

	/**
	 * Sends the packet, unless the connection is being closed.
	 */
	public final void sendPacket(P packet) {
		if (closing.get())
			return;
		if (!channel.isWritable()) {
			long pendingBytes = channel.bytesBeforeWritable();
			if (pendingBytes == Long.MAX_VALUE) // the channel is closed or being closed (it has no outbound buffer anymore)
				return;
			if (pendingBytes > getMaxPendingWriteBytes()) {
				// once, though the threads that broadcast to the connection keep sending until the event loop has closed it
				if (closing.compareAndSet(false, true)) {
					log.warn("{} has more than {} bytes waiting to be sent, disconnecting", this, getMaxPendingWriteBytes());
					channel.close();
				}
				return;
			}
		}
		channel.writeAndFlush(packet, channel.voidPromise());
	}

	/**
	 * Closes the connection after sending the packets that are already waiting to be sent. Packets sent afterwards are dropped.
	 */
	public final void close() {
		closeAfter(Unpooled.EMPTY_BUFFER);
	}

	/**
	 * Sends the packet and closes the connection afterwards. Packets sent afterwards are dropped. Without a packet (null), this is {@link #close()}.
	 */
	public final void close(P packet) {
		closeAfter(packet == null ? Unpooled.EMPTY_BUFFER : packet);
	}

	private void closeAfter(Object lastMessage) {
		if (!closing.compareAndSet(false, true))
			return;
		ChannelFuture lastWrite = channel.writeAndFlush(lastMessage);
		lastWrite.addListener(ChannelFutureListener.CLOSE);
		if (!lastWrite.isDone()) { // a client that doesn't read would otherwise keep the connection open forever
			Future<?> timeout = channel.eventLoop().schedule(() -> channel.close(), CLOSE_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
			channel.closeFuture().addListener(_ -> timeout.cancel(false)); // a pending timer would keep the closed connection in memory
		}
	}

	public final boolean isClosing() {
		return closing.get() || !channel.isActive();
	}

	/**
	 * @return The IP of the remote side, or "unconnected" for an outgoing connection that isn't established yet.
	 */
	public final String getIP() {
		InetSocketAddress address = remoteAddress;
		return address == null ? "unconnected" : address.getAddress().getHostAddress();
	}

	public final boolean isFromLoopback() {
		InetSocketAddress address = remoteAddress;
		return address != null && address.getAddress().isLoopbackAddress();
	}

	/**
	 * @return The channel of this connection. Writing to it directly bypasses the checks of {@link #sendPacket}.
	 */
	protected final Channel getChannel() {
		return channel;
	}

	final void onChannelActive() {
		if (remoteAddress == null)
			remoteAddress = (InetSocketAddress) channel.remoteAddress();
		roundTripSampler = RoundTripSampler.of(channel);
		nextRoundTripSampleNanos = System.nanoTime();
		onConnect();
	}

	/**
	 * Takes a new round trip sample if the last one is older than {@link #ROUND_TRIP_SAMPLE_INTERVAL_NANOS}. Called by the I/O thread for every
	 * received packet, so the sample is fresh whenever a packet is executed, and an idle connection costs nothing.
	 */
	final void sampleRoundTrip() {
		if (roundTripSampler == null)
			return;
		long now = System.nanoTime();
		if (now - nextRoundTripSampleNanos < 0)
			return;
		nextRoundTripSampleNanos = now + ROUND_TRIP_SAMPLE_INTERVAL_NANOS;
		long sample = roundTripSampler.sample();
		if (sample >= 0)
			roundTrip = sample;
	}

	/**
	 * @return The round trip time to the remote side in milliseconds as the kernel estimates it, rounded up, or -1 if the transport cannot measure
	 *         it (NIO) or no packet has arrived yet. The estimate is at most {@link #ROUND_TRIP_SAMPLE_INTERVAL_NANOS} old when a packet of this
	 *         connection is executed.
	 */
	public final int getRoundTripMillis() {
		long roundTrip = this.roundTrip;
		return roundTrip < 0 ? -1 : microsToMillis(roundTrip >>> 32);
	}

	/**
	 * @return The mean deviation of {@link #getRoundTripMillis()} in milliseconds, rounded up, or -1 if the round trip time is unknown. The kernel
	 *         expects nearly every round trip to stay below the round trip time plus four times this.
	 */
	public final int getRoundTripDeviationMillis() {
		long roundTrip = this.roundTrip;
		return roundTrip < 0 ? -1 : microsToMillis(roundTrip & 0xFFFFFFFFL);
	}

	private static int microsToMillis(long micros) {
		return (int) ((micros + 999) / 1000);
	}

	/**
	 * Writes the packet on an I/O thread. The same packet instance can be sent to several connections, whose I/O threads may differ, so it is
	 * written by one thread at a time.
	 */
	@SuppressWarnings("unchecked")
	final void encode(BaseServerPacket<?> packet, ByteBuf out) {
		synchronized (packet) {
			writePacket((P) packet, out);
		}
	}

	/**
	 * Queues the packet for execution after all previously received packets of this connection.
	 *
	 * @return False if the maximum number of packets is already waiting for execution.
	 */
	final boolean execute(BaseClientPacket<?> packet) {
		if (pendingPackets.incrementAndGet() > getMaxPendingPackets()) {
			pendingPackets.decrementAndGet();
			return false;
		}
		try {
			packetExecutor.execute(() -> {
				try {
					runPacket(packet);
				} finally {
					packetFinished();
				}
			});
		} catch (RuntimeException | Error e) { // the executor didn't take the packet, e.g. because it was shut down
			pendingPackets.decrementAndGet();
			throw e;
		}
		return true;
	}

	private void packetFinished() {
		// the I/O thread sets the flag before it reads the counter, and this thread does it the other way around, so at least one of them sees
		// that the last packet of the closed connection has finished
		if (pendingPackets.decrementAndGet() == 0 && disconnected)
			handleDisconnect();
	}

	/**
	 * Called by the I/O thread when the channel was closed. {@link #onDisconnect()} follows the last packet that is still queued or running, also
	 * if the packet executor runs the packets concurrently: the packets of a connection must not find its state cleaned up under them, and must
	 * not add to it what the cleanup has already removed.
	 */
	final void onChannelInactive() {
		disconnected = true;
		if (pendingPackets.get() == 0) {
			packetExecutor.execute(this::handleDisconnect);
			return;
		}
		long timeoutMillis = getDisconnectTimeoutMillis();
		if (timeoutMillis > 0) {
			// The timer is not one of the channel's event loop, which doesn't run its timers anymore once the network is shut down. The disconnect
			// is handled on a thread of its own: the packet executor may be the one that hangs, and the handling may block.
			disconnectTimeout = GlobalEventExecutor.INSTANCE.schedule(() -> {
				if (!disconnectHandled.get())
					Thread.ofPlatform().daemon().name("DisconnectTimeout").start(this::handleDisconnectAfterTimeout);
			}, timeoutMillis, TimeUnit.MILLISECONDS);
			if (disconnectHandled.get()) // the last packet finished before the timer was stored
				disconnectTimeout.cancel(false);
		}
	}

	private void handleDisconnectAfterTimeout() {
		if (disconnectHandled.compareAndSet(false, true)) {
			log.warn("{} still executes {} packet(s) {} ms after it was closed, handling the disconnect anyway", this, pendingPackets.get(),
				getDisconnectTimeoutMillis());
			onDisconnect();
		}
	}

	private void handleDisconnect() {
		if (disconnectHandled.compareAndSet(false, true)) {
			Future<?> disconnectTimeout = this.disconnectTimeout;
			if (disconnectTimeout != null)
				disconnectTimeout.cancel(false);
			onDisconnect();
		}
	}

	/**
	 * Executes the packet on a thread of the packet executor.
	 */
	protected void runPacket(BaseClientPacket<?> packet) {
		packet.run();
	}

	/**
	 * @return The packet for the given data, or null if it should be ignored. The data is only valid until the packet was read.
	 */
	protected abstract BaseClientPacket<?> createPacket(ByteBuf data);

	/**
	 * Writes the packet, including its size header, to the end of the buffer.
	 */
	@SuppressWarnings("unchecked")
	protected void writePacket(P packet, ByteBuf buffer) {
		((BaseServerPacket<NettyConnection<?, ?>>) packet).write(this, buffer);
	}

	/**
	 * @return True if a packet that could not be read closes the connection, false if it is just ignored.
	 */
	protected boolean isReadFailureFatal() {
		return true;
	}

	/**
	 * @return True if the remote side has authenticated itself. Connections that didn't authenticate within {@link #getAuthTimeoutMillis()} get
	 *         closed.
	 */
	protected boolean isAuthenticated() {
		return true;
	}

	/**
	 * @return The time in milliseconds the remote side has to authenticate itself, or 0 for no limit.
	 */
	protected long getAuthTimeoutMillis() {
		return 0;
	}

	/**
	 * @return The maximum number of received packets that may wait for execution before the connection gets closed.
	 */
	protected abstract int getMaxPendingPackets();

	/**
	 * @return The maximum number of bytes that may wait to be sent before the connection gets closed.
	 */
	protected long getMaxPendingWriteBytes() {
		return Long.MAX_VALUE;
	}

	/**
	 * @return The maximum time in milliseconds the remote side may not receive data while the send buffer is full, before the connection gets
	 *         closed.
	 */
	protected long getMaxSendStallMillis() {
		return 0;
	}

	/**
	 * @return The time in milliseconds {@link #onDisconnect()} waits for the packets that are still queued or running when the connection closes,
	 *         before it runs regardless of them on a thread of its own, or 0 to wait for them without limit. A connection whose disconnect
	 *         handling must not depend on a packet that hangs (it reconnects, or frees what others wait for) sets a limit.
	 */
	protected long getDisconnectTimeoutMillis() {
		return 0;
	}

	protected abstract void onConnect();

	/**
	 * Called once after the connection was closed and all of its pending packets were executed, or {@link #getDisconnectTimeoutMillis()} after
	 * it was closed if they take longer.
	 */
	protected abstract void onDisconnect();
}
