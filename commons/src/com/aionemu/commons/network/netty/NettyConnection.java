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
		if (prepare(packet))
			channel.writeAndFlush(packet, channel.voidPromise());
	}

	/**
	 * @return False if the packet can't be sent. The error is only logged, since it must not affect what the packet informs about.
	 */
	static boolean prepare(BaseServerPacket<?> packet) {
		try {
			packet.prepare();
			return true;
		} catch (Exception e) {
			log.error("Could not prepare {}", packet, e);
			return false;
		}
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
		onConnect();
	}

	/**
	 * Writes the packet on an I/O thread.
	 */
	@SuppressWarnings("unchecked")
	final void encode(BaseServerPacket<?> packet, ByteBuf out) {
		writePacket((P) packet, out);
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
	 * Encrypts the packet at the end of the buffer on an I/O thread, if the protocol is encrypted. The encryption may append data to the packet, but
	 * must update the size header then.
	 *
	 * @param start
	 *          Index of the packet's size header. Everything before belongs to other packets.
	 */
	protected void encrypt(ByteBuf buffer, int start) {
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
