package com.aionemu.commons.network.netty;

import static org.junit.jupiter.api.Assertions.*;

import java.io.DataInputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import java.util.stream.Stream;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import com.aionemu.commons.network.packet.BaseClientPacket;
import com.aionemu.commons.network.packet.BaseServerPacket;

import io.netty.buffer.ByteBuf;
import io.netty.channel.epoll.Epoll;
import io.netty.channel.uring.IoUring;

/**
 * The round trip time a connection reports, on real sockets of each transport, against the one a client measures with its own clock.
 * <p>
 * On plain loopback both are well below a millisecond. To test with a real delay, run the test in a network namespace of its own whose loopback
 * delays every packet, and pass the round trip that makes (twice the delay) as {@code roundtrip.expected.millis}:
 *
 * <pre>
 * unshare -rn sh -c 'ip link set lo up &amp;&amp; tc qdisc add dev lo root netem delay 50ms &amp;&amp; \
 *   ./mvnw -o -q test -pl commons -Dmaven.test.skip=false -Dtest=RoundTripTest -Droundtrip.expected.millis=100'
 * </pre>
 */
public class RoundTripTest {

	private static final int EXPECTED_MILLIS = Integer.getInteger("roundtrip.expected.millis", -1);
	/** Long enough for the connection to take more than one sample, which it does twice per second at most */
	private static final long PING_DURATION_MILLIS = 2500;

	@TestFactory
	public Stream<DynamicTest> reportsTheRoundTripTheClientSees() {
		return Stream.of(Transport.NIO, Transport.EPOLL, Transport.IO_URING)
			.map(t -> DynamicTest.dynamicTest(t.name(), () -> reportsTheRoundTripTheClientSees(t)));
	}

	private void reportsTheRoundTripTheClientSees(Transport transport) throws Exception {
		Assumptions.assumeTrue(transport != Transport.EPOLL || Epoll.isAvailable(), "epoll is unavailable");
		Assumptions.assumeTrue(transport != Transport.IO_URING || IoUring.isAvailable(), "io_uring is unavailable");
		int port;
		try (ServerSocket s = new ServerSocket(0)) {
			port = s.getLocalPort();
		}
		NettyServer server = new NettyServer(transport, 1);
		CompletableFuture<EchoConnection> serverSide = new CompletableFuture<>();
		try {
			server.bind(new InetSocketAddress("127.0.0.1", port), "round trip test", channel -> {
				EchoConnection connection = new EchoConnection(channel);
				NettyPipeline.init(channel, connection, 64);
				serverSide.complete(connection);
			});
			try (Socket client = new Socket("127.0.0.1", port)) {
				client.setTcpNoDelay(true);
				long[] clientMillis = ping(client);
				EchoConnection connection = serverSide.get(5, TimeUnit.SECONDS);
				int roundTrip = connection.getRoundTripMillis(), deviation = connection.getRoundTripDeviationMillis();
				long clientMedian = clientMillis[clientMillis.length / 2];
				System.out.printf("%s: kernel %d ms (deviation %d ms), client median %d ms, min %d, max %d over %d pings%n", transport, roundTrip,
					deviation, clientMedian, clientMillis[0], clientMillis[clientMillis.length - 1], clientMillis.length);
				if (transport == Transport.NIO) {
					assertEquals(-1, roundTrip, "NIO cannot measure the round trip");
					assertEquals(-1, deviation);
					return;
				}
				assertTrue(roundTrip >= 0, "no round trip sample");
				assertTrue(deviation >= 0);
				// the kernel rounds up to whole ms here, the client's clock includes a little Java on both ends
				assertTrue(Math.abs(roundTrip - clientMedian) <= Math.max(3, clientMedian / 10),
					"kernel " + roundTrip + " ms, client " + clientMedian + " ms");
				if (EXPECTED_MILLIS >= 0)
					assertTrue(Math.abs(roundTrip - EXPECTED_MILLIS) <= Math.max(3, EXPECTED_MILLIS / 10),
						"kernel " + roundTrip + " ms, expected " + EXPECTED_MILLIS + " ms");
			}
		} finally {
			server.shutdown();
		}
	}

	/**
	 * Sends a packet and waits for its echo, again and again for {@link #PING_DURATION_MILLIS}. Every packet also acknowledges the previous echo,
	 * as the game client's steady stream of packets does, so no delayed acknowledgement makes the kernel's estimate larger than the round trip.
	 *
	 * @return The round trips the client measured, sorted
	 */
	private static long[] ping(Socket client) throws Exception {
		OutputStream out = client.getOutputStream();
		DataInputStream in = new DataInputStream(client.getInputStream());
		long[] millis = new long[10000];
		int count = 0;
		long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(PING_DURATION_MILLIS);
		byte[] frame = { 7, 0, 1, 1, 2, 3, 4 };
		byte[] echo = new byte[frame.length];
		while (System.nanoTime() < end && count < millis.length) {
			long start = System.nanoTime();
			out.write(frame);
			out.flush();
			in.readFully(echo);
			millis[count++] = Math.round((System.nanoTime() - start) / 1e6);
			assertArrayEquals(frame, echo);
			if (EXPECTED_MILLIS < 0)
				Thread.sleep(1); // plain loopback would ping a hundred thousand times per second
		}
		long[] result = Arrays.copyOf(millis, count);
		Arrays.sort(result);
		return result;
	}

	private enum State {
		CONNECTED
	}

	private static class EchoPacket extends BaseServerPacket<EchoConnection> {

		static {
			register(1, EchoPacket.class);
		}

		private final int value;

		EchoPacket(int value) {
			this.value = value;
		}

		@Override
		protected void writeImpl(EchoConnection con) {
			writeD(value);
		}
	}

	private static class PingPacket extends BaseClientPacket<EchoConnection> {

		static {
			register(1, PingPacket.class, Set.of(State.CONNECTED));
		}

		private int value;

		PingPacket(EchoConnection connection) {
			setConnection(connection);
		}

		@Override
		protected void readImpl() {
			value = readD();
		}

		@Override
		protected void runImpl() {
			getConnection().sendPacket(new EchoPacket(value));
		}
	}

	private static class EchoConnection extends NettyConnection<EchoPacket, State> {

		EchoConnection(io.netty.channel.Channel channel) {
			super(channel, Runnable::run, State.CONNECTED);
		}

		@Override
		protected BaseClientPacket<?> createPacket(ByteBuf data) {
			return data.readUnsignedByte() == 1 ? new PingPacket(this) : null;
		}

		@Override
		protected int getMaxPendingPackets() {
			return 10;
		}

		@Override
		protected void onConnect() {
		}

		@Override
		protected void onDisconnect() {
		}
	}
}
