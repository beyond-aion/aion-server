package com.aionemu.commons.network.netty;

import static org.junit.jupiter.api.Assertions.*;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.aionemu.commons.network.packet.BaseClientPacket;
import com.aionemu.commons.network.packet.BaseServerPacket;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;

public class NettyConnectionTest {

	private static final int MAX_PACKET_SIZE = 64;

	private EmbeddedChannel channel;
	private TestConnection connection;

	private static class TestServerPacket extends BaseServerPacket<TestConnection> {

		static {
			register(1, TestServerPacket.class);
		}

		private final int bodySize;
		private final boolean fail;
		private Runnable onPrepare = () -> {
		};

		TestServerPacket(int bodySize, boolean fail) {
			this.bodySize = bodySize;
			this.fail = fail;
		}

		@Override
		public void prepare() {
			onPrepare.run();
		}

		@Override
		protected void writeOpcode() {
		}

		@Override
		protected void writeImpl(TestConnection con) {
			for (int i = 0; i < bodySize; i++) {
				writeC(i);
				if (i % 16 == 0)
					Thread.yield(); // gives other threads writing the same packet a chance to interfere
			}
			if (fail)
				throw new IllegalStateException("test");
		}
	}

	private static class TestClientPacket extends BaseClientPacket<TestConnection> {

		static {
			register(1, TestClientPacket.class, Set.of(State.CONNECTED));
		}

		private int value;

		TestClientPacket(TestConnection testConnection) {
			setConnection(testConnection);
		}

		@Override
		protected void readImpl() {
			value = readD();
		}

		@Override
		protected void runImpl() {
			getConnection().packetAction.accept(value);
			getConnection().executed.add(value);
		}
	}

	private enum State {
		CONNECTED
	}

	private static class TestConnection extends NettyConnection<TestServerPacket, State> {

		private final Queue<Runnable> tasks;
		private final List<Integer> executed = new CopyOnWriteArrayList<>();
		private final AtomicInteger disconnects = new AtomicInteger();
		private final CountDownLatch disconnectLatch = new CountDownLatch(1);
		private volatile IntConsumer packetAction = _ -> {};
		private Consumer<ByteBuf> packetWritten = _ -> {};
		private volatile List<Integer> executedBeforeDisconnect;
		private boolean readFailureFatal = true;
		private volatile boolean disconnected;
		private volatile long disconnectTimeoutMillis;
		private int createdPackets;

		TestConnection(EmbeddedChannel channel, Queue<Runnable> tasks) {
			super(channel, tasks::add, State.CONNECTED);
			this.tasks = tasks;
		}

		TestConnection(EmbeddedChannel channel, Executor packetExecutor) {
			super(channel, packetExecutor, State.CONNECTED);
			this.tasks = null;
		}

		void runTasks() {
			for (Runnable task; (task = tasks.poll()) != null;)
				task.run();
		}

		@Override
		protected BaseClientPacket<?> createPacket(ByteBuf data) {
			createdPackets++;
			return new TestClientPacket(this);
		}

		@Override
		protected void writePacket(TestServerPacket packet, ByteBuf buffer) {
			super.writePacket(packet, buffer);
			packetWritten.accept(buffer);
		}

		@Override
		protected boolean isReadFailureFatal() {
			return readFailureFatal;
		}

		@Override
		protected int getMaxPendingPackets() {
			return 3;
		}

		@Override
		protected long getDisconnectTimeoutMillis() {
			return disconnectTimeoutMillis;
		}

		@Override
		protected void onConnect() {
		}

		@Override
		protected void onDisconnect() {
			executedBeforeDisconnect = List.copyOf(executed);
			disconnected = true;
			disconnects.incrementAndGet();
			disconnectLatch.countDown();
		}
	}

	@BeforeEach
	public void connect() throws Exception {
		channel = newChannel();
		connection = new TestConnection(channel, new ArrayDeque<>());
		NettyPipeline.init(channel, connection, MAX_PACKET_SIZE);
		channel.register();
	}

	private static EmbeddedChannel newChannel() {
		InetSocketAddress client = new InetSocketAddress("127.0.0.1", 50000);
		return new EmbeddedChannel(false, false) {

			@Override
			protected SocketAddress remoteAddress0() {
				return client;
			}
		};
	}

	/**
	 * @return A connection whose packets are executed concurrently, like those of the connections between the servers.
	 */
	private static TestConnection connectWithConcurrentPackets(Executor packetExecutor) throws Exception {
		EmbeddedChannel channel = newChannel();
		TestConnection connection = new TestConnection(channel, packetExecutor);
		NettyPipeline.init(channel, connection, MAX_PACKET_SIZE);
		channel.register();
		return connection;
	}

	@AfterEach
	public void close() {
		channel.finishAndReleaseAll();
	}

	private static ByteBuf clientPacket(int value) {
		return Unpooled.buffer().writeShortLE(6).writeIntLE(value);
	}

	/**
	 * @return The bodies of the sent packets, without empty writes.
	 */
	private List<byte[]> sentPackets() {
		List<byte[]> packets = new ArrayList<>();
		for (ByteBuf out; (out = channel.readOutbound()) != null;) {
			if (out.isReadable()) {
				assertEquals(out.readableBytes(), out.readUnsignedShortLE());
				packets.add(ByteBufUtil.getBytes(out));
			}
			out.release();
		}
		return packets;
	}

	@Test
	public void executesPacketsInOrder() {
		for (int i = 0; i < 3; i++)
			channel.writeInbound(clientPacket(i));
		connection.runTasks();
		assertEquals(List.of(0, 1, 2), connection.executed);
	}

	@Test
	public void closesWhenTooManyPacketsWaitForExecution() {
		for (int i = 0; i < 3; i++)
			channel.writeInbound(clientPacket(i));
		assertTrue(channel.isOpen());
		channel.writeInbound(clientPacket(3));
		assertFalse(channel.isOpen());
		connection.runTasks();
		assertEquals(List.of(0, 1, 2), connection.executed);
		assertTrue(connection.disconnected, "onDisconnect must run after the pending packets");
	}

	@Test
	public void disconnectsAConnectionWithoutPendingPackets() {
		channel.close();
		assertFalse(connection.disconnected, "onDisconnect must run on the packet executor");
		connection.runTasks();
		assertEquals(1, connection.disconnects.get());
	}

	@Test
	public void disconnectsAfterThePacketsThatAreStillRunningConcurrently() throws Exception {
		try (ExecutorService threads = Executors.newCachedThreadPool()) {
			TestConnection connection = connectWithConcurrentPackets(threads);
			CountDownLatch running = new CountDownLatch(2);
			CountDownLatch finish = new CountDownLatch(1);
			connection.packetAction = _ -> {
				running.countDown();
				try {
					finish.await();
				} catch (InterruptedException e) {
					throw new IllegalStateException(e);
				}
			};
			EmbeddedChannel channel = (EmbeddedChannel) connection.getChannel();
			try {
				channel.writeInbound(clientPacket(1));
				channel.writeInbound(clientPacket(2));
				assertTrue(running.await(5, TimeUnit.SECONDS));
				channel.close();
				// an idle thread of the pool would run onDisconnect right away, if it was just queued behind the packets
				assertFalse(connection.disconnectLatch.await(200, TimeUnit.MILLISECONDS), "onDisconnect ran while packets were still running");
			} finally {
				finish.countDown(); // also if the test fails, or the packet threads would never end
			}
			assertTrue(connection.disconnectLatch.await(5, TimeUnit.SECONDS));
			assertEquals(2, connection.executedBeforeDisconnect.size());
			assertEquals(1, connection.disconnects.get());
			channel.finishAndReleaseAll();
		}
	}

	@Test
	public void disconnectsAfterItsTimeoutWhileAPacketHangs() throws Exception {
		try (ExecutorService thread = Executors.newSingleThreadExecutor()) { // the hanging packet blocks the whole packet executor
			TestConnection connection = connectWithConcurrentPackets(thread);
			connection.disconnectTimeoutMillis = 100;
			CountDownLatch running = new CountDownLatch(1);
			CountDownLatch finish = new CountDownLatch(1);
			connection.packetAction = _ -> {
				running.countDown();
				try {
					finish.await();
				} catch (InterruptedException e) {
					throw new IllegalStateException(e);
				}
			};
			EmbeddedChannel channel = (EmbeddedChannel) connection.getChannel();
			try {
				channel.writeInbound(clientPacket(1));
				assertTrue(running.await(5, TimeUnit.SECONDS));
				long closed = System.nanoTime();
				channel.close();
				assertTrue(connection.disconnectLatch.await(5, TimeUnit.SECONDS), "onDisconnect waits for the hanging packet");
				assertTrue(System.nanoTime() - closed >= TimeUnit.MILLISECONDS.toNanos(100), "onDisconnect ran before the timeout");
				assertEquals(List.of(), connection.executedBeforeDisconnect);
			} finally {
				finish.countDown();
			}
			thread.submit(() -> {}).get(); // the packet has finished
			assertEquals(1, connection.disconnects.get(), "the end of the packet must not handle the disconnect again");
			channel.finishAndReleaseAll();
		}
	}

	@Test
	public void theTimeoutDoesNotDisconnectAgainAfterThePacketsHaveFinished() throws Exception {
		try (ExecutorService threads = Executors.newCachedThreadPool()) {
			TestConnection connection = connectWithConcurrentPackets(threads);
			connection.disconnectTimeoutMillis = 100;
			CountDownLatch running = new CountDownLatch(1);
			CountDownLatch finish = new CountDownLatch(1);
			connection.packetAction = _ -> {
				running.countDown();
				try {
					finish.await();
				} catch (InterruptedException e) {
					throw new IllegalStateException(e);
				}
			};
			EmbeddedChannel channel = (EmbeddedChannel) connection.getChannel();
			try {
				channel.writeInbound(clientPacket(1));
				assertTrue(running.await(5, TimeUnit.SECONDS));
				channel.close(); // starts the timeout, a packet is still running
			} finally {
				finish.countDown();
			}
			assertTrue(connection.disconnectLatch.await(5, TimeUnit.SECONDS));
			assertEquals(List.of(1), connection.executedBeforeDisconnect);
			Thread.sleep(300);
			assertEquals(1, connection.disconnects.get());
			channel.finishAndReleaseAll();
		}
	}

	@Test
	public void disconnectsOnceWhenTheLastPacketFinishesWhileTheChannelCloses() throws Exception {
		List<TestConnection> connections = new ArrayList<>();
		try (ExecutorService threads = Executors.newFixedThreadPool(4)) {
			for (int i = 0; i < 3000; i++) {
				TestConnection connection = connectWithConcurrentPackets(threads);
				connections.add(connection);
				EmbeddedChannel channel = (EmbeddedChannel) connection.getChannel();
				int packets = 1 + i % 3;
				for (int value = 0; value < packets; value++)
					channel.writeInbound(clientPacket(value));
				if (i % 2 == 0)
					Thread.yield();
				channel.close(); // races with the end of the packets
				assertTrue(connection.disconnectLatch.await(5, TimeUnit.SECONDS), "onDisconnect didn't run");
				assertEquals(packets, connection.executedBeforeDisconnect.size(), "onDisconnect ran before all packets were executed");
				channel.finishAndReleaseAll();
			}
		}
		for (TestConnection connection : connections) // all packet threads have finished, so a second onDisconnect would have happened by now
			assertEquals(1, connection.disconnects.get());
	}

	@Test
	public void ignoresThePacketsThatFollowInTheSameDataAfterClosing() {
		ByteBuf data = Unpooled.buffer();
		for (int i = 0; i < 100; i++)
			data.writeShortLE(6).writeIntLE(i);
		channel.writeInbound(data);
		assertFalse(channel.isOpen());
		assertEquals(4, connection.createdPackets, "the fourth packet exceeds the limit of waiting packets and closes the channel");
	}

	@Test
	public void closesOnAPacketThatIsTooShortIfReadFailuresAreFatal() {
		channel.writeInbound(Unpooled.buffer().writeShortLE(4).writeShortLE(1));
		assertFalse(channel.isOpen());
	}

	@Test
	public void ignoresAPacketThatIsTooShortOtherwise() {
		connection.readFailureFatal = false;
		channel.writeInbound(Unpooled.buffer().writeShortLE(4).writeShortLE(1));
		channel.writeInbound(clientPacket(7));
		assertTrue(channel.isOpen());
		connection.runTasks();
		assertEquals(List.of(7), connection.executed);
	}

	@Test
	public void closesOnAnEmptyPacket() {
		channel.writeInbound(Unpooled.buffer().writeShortLE(2));
		assertFalse(channel.isOpen());
	}

	@Test
	public void closesOnAPacketLargerThanTheLimit() {
		channel.writeInbound(Unpooled.buffer().writeShortLE(MAX_PACKET_SIZE + 1).writeZero(4));
		assertFalse(channel.isOpen());
	}

	@Test
	public void dropsPacketsThatAreTooLargeOrFailToWrite() {
		connection.sendPacket(new TestServerPacket(MAX_PACKET_SIZE - 1, false));
		connection.sendPacket(new TestServerPacket(3, true));
		connection.sendPacket(new TestServerPacket(MAX_PACKET_SIZE - 2, false));
		List<byte[]> sent = sentPackets();
		assertEquals(1, sent.size());
		assertEquals(MAX_PACKET_SIZE - 2, sent.getFirst().length);
		assertTrue(channel.isOpen());
	}

	@Test
	public void sendsPendingPacketsBeforeClosingAndDropsLaterOnes() {
		connection.sendPacket(new TestServerPacket(1, false));
		connection.close();
		connection.sendPacket(new TestServerPacket(2, false));
		connection.close(new TestServerPacket(3, false));
		assertEquals(1, sentPackets().size());
		assertFalse(channel.isOpen());
	}

	@Test
	public void closesWithoutAPacket() {
		connection.sendPacket(new TestServerPacket(1, false));
		connection.close(null);
		assertEquals(1, sentPackets().size());
		assertFalse(channel.isOpen());
	}

	@Test
	public void closesAfterATimeoutIfTheLastPacketCantBeSent() {
		channel.pipeline().addFirst(new ChannelOutboundHandlerAdapter() {

			@Override
			public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
				// like a client that doesn't read: the write never completes
			}
		});
		connection.close(new TestServerPacket(1, false));
		channel.runPendingTasks();
		assertTrue(channel.isOpen());
		channel.advanceTimeBy(2, TimeUnit.SECONDS);
		channel.runScheduledPendingTasks();
		assertFalse(channel.isOpen());
	}

	@Test
	public void writesAPacketSharedByConnectionsOfDifferentThreadsCorrectly() throws Exception {
		TestServerPacket shared = new TestServerPacket(4000, false);
		ByteBuf expected = Unpooled.buffer();
		connection.encode(shared, expected);
		try (ExecutorService threads = Executors.newFixedThreadPool(8)) {
			List<Future<ByteBuf>> results = new ArrayList<>();
			for (int i = 0; i < 64; i++) {
				results.add(threads.submit(() -> {
					ByteBuf out = Unpooled.buffer();
					connection.encode(shared, out);
					return out;
				}));
			}
			for (Future<ByteBuf> result : results)
				assertEquals(expected, result.get());
		}
	}

	@Test
	public void sendsPacketsInOneBufferUntilTheNextFlush() {
		for (int i = 1; i <= 3; i++)
			channel.write(new TestServerPacket(i, false), channel.voidPromise());
		assertNull(channel.readOutbound());
		channel.flush();
		ByteBuf out = channel.readOutbound();
		for (int i = 1; i <= 3; i++) {
			int size = out.readUnsignedShortLE();
			out.skipBytes(size - 2);
		}
		assertFalse(out.isReadable());
		out.release();
		assertNull(channel.readOutbound());
	}

	@Test
	public void passesOnAFullBufferWithoutFlush() {
		int writtenBytes = 0;
		while (channel.unsafe().outboundBuffer().totalPendingWriteBytes() == 0) {
			assertTrue(writtenBytes < PacketEncoder.MAX_BUFFER_SIZE + MAX_PACKET_SIZE, "the buffer grows without limit");
			channel.write(new TestServerPacket(50, false), channel.voidPromise());
			writtenBytes += 52;
		}
	}

	@Test
	public void writesOtherMessagesAfterThePacketsBeforeThem() {
		channel.write(new TestServerPacket(1, false), channel.voidPromise());
		ByteBuf raw = Unpooled.buffer().writeByte(42);
		channel.writeAndFlush(raw);
		ByteBuf packet = channel.readOutbound();
		assertNotSame(raw, packet);
		packet.release();
		assertSame(raw, channel.readOutbound());
		raw.release();
	}

	@Test
	public void completesThePromiseOfAPacketAndReleasesUnsentPackets() {
		assertTrue(channel.writeAndFlush(new TestServerPacket(1, false)).isSuccess());
		assertTrue(channel.writeAndFlush(new TestServerPacket(1, true)).isSuccess()); // dropped, but nobody may wait for it forever
		sentPackets();
		List<ByteBuf> buffers = new ArrayList<>();
		connection.packetWritten = buffers::add;
		channel.write(new TestServerPacket(1, false), channel.voidPromise());
		channel.unsafe().closeForcibly();
		channel.finishAndReleaseAll();
		assertEquals(1, buffers.size());
		assertEquals(0, buffers.getFirst().refCnt());
	}

	@Test
	public void broadcastKeepsTheOrderOfPackets() {
		PacketBroadcast<TestServerPacket> broadcast = new PacketBroadcast<>(new TestServerPacket(2, false));
		assertTrue(broadcast.isEmpty());
		connection.sendPacket(new TestServerPacket(1, false));
		broadcast.add(connection);
		assertFalse(broadcast.isEmpty());
		broadcast.send();
		connection.sendPacket(new TestServerPacket(3, false));
		assertEquals(List.of(1, 2, 3), sentPackets().stream().map(p -> p.length).toList());
	}

	@Test
	public void preparesPacketsBeforeQueueingThem() {
		List<Integer> packetsSentBefore = new ArrayList<>();
		TestServerPacket packet = new TestServerPacket(1, false);
		packet.onPrepare = () -> packetsSentBefore.add(sentPackets().size());
		connection.sendPacket(packet);
		assertEquals(List.of(0), packetsSentBefore);
		assertEquals(1, sentPackets().size());
		PacketBroadcast<TestServerPacket> broadcast = new PacketBroadcast<>(packet);
		broadcast.send();
		assertEquals(1, packetsSentBefore.size()); // there is no receiver yet
		broadcast.add(connection);
		broadcast.send();
		assertEquals(List.of(0, 0), packetsSentBefore.subList(0, 2));
		assertEquals(1, sentPackets().size());
	}

	@Test
	public void dropsPacketsThatCannotBePrepared() {
		TestServerPacket packet = new TestServerPacket(1, false);
		packet.onPrepare = () -> {
			throw new IllegalStateException("test");
		};
		connection.sendPacket(packet);
		PacketBroadcast<TestServerPacket> broadcast = new PacketBroadcast<>(packet);
		broadcast.add(connection);
		broadcast.send();
		connection.sendPacket(new TestServerPacket(2, false));
		assertEquals(List.of(2), sentPackets().stream().map(p -> p.length).toList());
	}

	@Test
	public void broadcastSkipsClosingConnections() {
		PacketBroadcast<TestServerPacket> broadcast = new PacketBroadcast<>(new TestServerPacket(2, false));
		broadcast.add(connection);
		connection.close();
		broadcast.send();
		assertTrue(sentPackets().isEmpty());
	}
}
