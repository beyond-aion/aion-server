package com.aionemu.gameserver.network.aion;

import static org.junit.jupiter.api.Assertions.*;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.configs.network.NetworkConfig;
import com.aionemu.gameserver.network.aion.serverpackets.SM_KEY;
import com.aionemu.gameserver.network.aion.serverpackets.SM_TIME_CHECK;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;

/**
 * Runs Aion client traffic through the real game server pipeline. The client side of the protocol (frame, opcode obfuscation, key derivation and
 * cipher) is implemented here independently of the server's {@code Crypt}, following the protocol description, so a mistake shared by both
 * directions of the server code still fails the tests.
 */
public class AionPipelineTest {

	private static final byte[] STATIC_KEY = "nKO/WctQ0AVLbpzfBkS6NevDYT8ourG5CRlmdjyJ72aswx4EPq1UgZhFMXH?3iI9".getBytes(StandardCharsets.US_ASCII);
	private static final int CM_TIME_CHECK = 18;

	private final Queue<Runnable> packetTasks = new ArrayDeque<>();
	private EmbeddedChannel channel;
	private AionConnection connection;
	private long serverKey, clientKey;
	private ByteBuf received = Unpooled.EMPTY_BUFFER;

	@BeforeAll
	public static void initConfig() {
		NetworkConfig.PACKET_PROCESSOR_MAX_PENDING_PACKETS_PER_CONNECTION = 500;
		NetworkConfig.MAX_PENDING_SEND_KILOBYTES = 4096;
		NetworkConfig.MAX_SEND_STALL_SECONDS = 60;
		NetworkConfig.SEND_INTERVAL_MILLIS = 1;
		NetworkConfig.CLIENT_AUTH_TIMEOUT_SECONDS = 60;
	}

	@BeforeEach
	public void connect() throws Exception {
		InetSocketAddress client = new InetSocketAddress("127.0.0.1", 50000);
		channel = new EmbeddedChannel(false, false) {

			@Override
			protected SocketAddress remoteAddress0() {
				return client;
			}
		};
		connection = AionConnection.initChannel(channel, packetTasks::add);
		channel.register();
		channel.runPendingTasks();

		ByteBuf key = channel.readOutbound();
		assertNotNull(key, "SM_KEY was not sent");
		int size = key.readUnsignedShortLE();
		assertEquals(size - 2, key.readableBytes());
		assertEquals(new SM_KEY().getOpcode(), (key.readUnsignedShortLE() ^ 0xDF) - 207);
		assertEquals(0x44, key.readByte(), "SM_KEY is sent unencrypted");
		key.skipBytes(2);
		int seed = key.readIntLE();
		key.release();
		long key32 = ((seed - 0x3FF2CCCF) ^ 0xCD92E4DF) & 0xFFFFFFFFL;
		serverKey = clientKey = key32 | 0x87546CA1L << 32;
	}

	@AfterEach
	public void close() {
		received.release();
		channel.finishAndReleaseAll();
	}

	/**
	 * @return The opcode and body of the next server packet, decrypted.
	 */
	private ServerPacket readServerPacket() {
		while (!received.isReadable()) { // a dropped packet can leave an empty write
			received.release();
			channel.advanceTimeBy(1, TimeUnit.MILLISECONDS); // packets sent in quick succession are sent together
			channel.runPendingTasks();
			channel.runScheduledPendingTasks();
			received = channel.readOutbound();
			if (received == null)
				received = Unpooled.EMPTY_BUFFER;
			assertNotSame(Unpooled.EMPTY_BUFFER, received, "no packet was sent");
		}
		byte[] data = new byte[received.readUnsignedShortLE() - 2];
		received.readBytes(data);
		byte prev = 0;
		for (int i = 0; i < data.length; i++) {
			byte cipher = data[i];
			data[i] ^= (byte) (serverKey >>> ((i & 7) * 8));
			if (i > 0)
				data[i] ^= (byte) (STATIC_KEY[i & 63] ^ prev);
			prev = cipher;
		}
		serverKey += data.length;
		ByteBuf plain = Unpooled.wrappedBuffer(data);
		int wireOpcode = plain.readUnsignedShortLE();
		assertEquals(0x44, plain.readByte(), "server packet marker");
		assertEquals(~wireOpcode & 0xFFFF, plain.readUnsignedShortLE(), "complement of the opcode");
		return new ServerPacket((wireOpcode ^ 0xDF) - 207, plain);
	}

	private record ServerPacket(int opcode, ByteBuf body) {}

	private ByteBuf clientPacket(int opcode, byte[] body) {
		int wireOpcode = ((((opcode + 207) ^ 0xEF) + 0xC) ^ 0xEF) & 0xFFFF;
		ByteBuf plain = Unpooled.buffer().writeShortLE(wireOpcode).writeByte(0x65).writeShortLE(~wireOpcode).writeBytes(body);
		byte[] data = new byte[plain.readableBytes()];
		plain.readBytes(data);
		for (int i = 0; i < data.length; i++) {
			data[i] ^= (byte) (clientKey >>> ((i & 7) * 8));
			if (i > 0)
				data[i] ^= (byte) (STATIC_KEY[i & 63] ^ data[i - 1]);
		}
		clientKey += data.length;
		return frame(data);
	}

	private static ByteBuf frame(byte[] data) {
		return Unpooled.buffer().writeShortLE(data.length + 2).writeBytes(data);
	}

	private static byte[] timeCheckBody(int nanoTime) {
		return ByteBufUtil.getBytes(Unpooled.buffer(4).writeIntLE(nanoTime));
	}

	private void runPackets() {
		for (Runnable task; (task = packetTasks.poll()) != null;)
			task.run();
	}

	private static class TestPacket extends AionServerPacket {

		static {
			register(999, TestPacket.class);
		}

		private final int bodySize;
		private final boolean fail;

		TestPacket(int bodySize, boolean fail) {
			this.bodySize = bodySize;
			this.fail = fail;
		}

		@Override
		protected void writeImpl(AionConnection con) {
			writeB(new byte[bodySize]);
			if (fail)
				throw new IllegalStateException("test");
		}
	}

	@Test
	public void decryptsClientPacketsAndEncryptsTheAnswers() {
		for (int nanoTime : new int[] { 12345, -7 }) {
			channel.writeInbound(clientPacket(CM_TIME_CHECK, timeCheckBody(nanoTime)));
			assertEquals(1, packetTasks.size(), "the packet was not queued for execution");
			runPackets();
			ServerPacket timeCheck = readServerPacket();
			assertEquals(new SM_TIME_CHECK(0).getOpcode(), timeCheck.opcode());
			timeCheck.body().skipBytes(4); // server up time
			assertEquals(nanoTime, timeCheck.body().readIntLE());
		}
		assertTrue(channel.isOpen());
	}

	@Test
	public void dropsOversizedServerPacketsWithoutLosingTheCipherState() {
		connection.sendPacket(new TestPacket(AionServerPacket.MAX_CLIENT_SUPPORTED_PACKET_SIZE, false));
		connection.sendPacket(new TestPacket(AionServerPacket.MAX_BODY_SIZE, false));
		ServerPacket packet = readServerPacket();
		assertEquals(999, packet.opcode());
		assertEquals(AionServerPacket.MAX_BODY_SIZE, packet.body().readableBytes());
		assertNull(channel.readOutbound());
		assertTrue(channel.isOpen());
	}

	@Test
	public void dropsServerPacketsThatFailToWriteWithoutLosingTheCipherState() {
		connection.sendPacket(new TestPacket(10, true));
		connection.sendPacket(new TestPacket(3, false));
		assertEquals(3, readServerPacket().body().readableBytes());
		assertTrue(channel.isOpen());
	}

	/**
	 * Its body is a number that grows with every {@link #writeImpl()}.
	 */
	private static class SharedTestPacket extends SharedServerPacket {

		static {
			register(996, SharedTestPacket.class);
		}

		private int writes;

		@Override
		protected void writeImpl() {
			writeD(++writes);
		}
	}

	@Test
	public void encryptsEachPacketOfOneBufferSeparately() {
		readServerPacketsOfSize(20, 8, 1, 0, 200, 13);
		readServerPacketsOfSize(7, 64);
	}

	private void readServerPacketsOfSize(int... bodySizes) {
		connection.sendPacket(new TestPacket(5, false)); // sent immediately, the following ones together a millisecond later
		for (int size : bodySizes) {
			connection.sendPacket(new TestPacket(size, false));
			connection.sendPacket(new TestPacket(size, true));
		}
		assertEquals(5, readServerPacket().body().readableBytes());
		for (int size : bodySizes) {
			ServerPacket packet = readServerPacket();
			assertEquals(999, packet.opcode());
			assertArrayEquals(new byte[size], ByteBufUtil.getBytes(packet.body()));
		}
		assertFalse(received.isReadable());
	}

	@Test
	public void writesSharedPacketsOnlyOnce() {
		SharedTestPacket packet = new SharedTestPacket();
		for (int i = 0; i < 3; i++)
			connection.sendPacket(packet);
		for (int i = 0; i < 3; i++) {
			ServerPacket received = readServerPacket();
			assertEquals(996, received.opcode());
			assertEquals(1, received.body().readIntLE());
			assertFalse(received.body().isReadable());
		}
	}

	@Test
	public void writesTheSamePacketInstanceAgain() {
		AionServerPacket packet = new TestPacket(100, false);
		connection.sendPacket(packet);
		connection.sendPacket(packet);
		assertEquals(100, readServerPacket().body().readableBytes());
		assertEquals(100, readServerPacket().body().readableBytes());
	}

	@Test
	public void ignoresAPacketThatIsTooShort() {
		channel.writeInbound(clientPacket(CM_TIME_CHECK, new byte[2]));
		assertTrue(packetTasks.isEmpty());
		assertTrue(channel.isOpen());
		channel.writeInbound(clientPacket(CM_TIME_CHECK, timeCheckBody(1)));
		assertEquals(1, packetTasks.size(), "the cipher state got out of sync");
	}

	@Test
	public void ignoresUnknownOpcodes() {
		channel.writeInbound(clientPacket(1, new byte[8]));
		assertTrue(packetTasks.isEmpty());
		assertTrue(channel.isOpen());
	}

	@Test
	public void ignoresPacketsEncryptedForThePreviousConnectionBeforeTheFirstValidOne() {
		byte[] garbage = new byte[16];
		for (int i = 0; i < 5; i++)
			channel.writeInbound(frame(garbage));
		assertTrue(channel.isOpen());
		channel.writeInbound(clientPacket(CM_TIME_CHECK, timeCheckBody(1)));
		assertEquals(1, packetTasks.size(), "the cipher state got out of sync");
		assertTrue(channel.isOpen());
	}

	@Test
	public void closesAfterMorePacketsForThePreviousConnectionThanTheClientCanHold() {
		byte[] garbage = new byte[8190];
		for (int i = 0; i < 8; i++) // 65,536 bytes, the client's send buffer holds 66,560
			channel.writeInbound(frame(garbage));
		assertTrue(channel.isOpen());
		for (int i = 0; i < 3; i++)
			channel.writeInbound(frame(garbage));
		assertFalse(channel.isOpen());
	}

	@Test
	public void closesAfterThreePacketsThatCantBeDecrypted() {
		channel.writeInbound(clientPacket(CM_TIME_CHECK, timeCheckBody(1)));
		byte[] garbage = new byte[16];
		channel.writeInbound(frame(garbage));
		channel.writeInbound(frame(garbage));
		assertTrue(channel.isOpen());
		channel.writeInbound(frame(garbage));
		assertFalse(channel.isOpen());
	}

	@Test
	public void closesOnAnEmptyPacket() {
		channel.writeInbound(Unpooled.buffer().writeShortLE(2));
		assertFalse(channel.isOpen());
	}

	@Test
	public void closesOnASizeHeaderBelowItsOwnSize() {
		channel.writeInbound(Unpooled.buffer().writeShortLE(1).writeZero(8));
		assertFalse(channel.isOpen());
	}

	@Test
	public void closesOnAPacketLargerThanTheLimitBeforeReceivingIt() {
		channel.writeInbound(Unpooled.buffer().writeShortLE(AionConnection.MAX_PACKET_SIZE + 1).writeZero(16));
		assertFalse(channel.isOpen());
	}

	@Test
	public void closesWhenTooManyPacketsWaitForExecution() {
		int maxPending = NetworkConfig.PACKET_PROCESSOR_MAX_PENDING_PACKETS_PER_CONNECTION;
		NetworkConfig.PACKET_PROCESSOR_MAX_PENDING_PACKETS_PER_CONNECTION = 2;
		try {
			for (int i = 0; i < 2; i++)
				channel.writeInbound(clientPacket(CM_TIME_CHECK, timeCheckBody(i)));
			assertTrue(channel.isOpen());
			channel.writeInbound(clientPacket(CM_TIME_CHECK, timeCheckBody(2)));
			assertFalse(channel.isOpen());
		} finally {
			NetworkConfig.PACKET_PROCESSOR_MAX_PENDING_PACKETS_PER_CONNECTION = maxPending;
		}
	}

	@Test
	public void closesWhenTheClientDoesntAuthenticateInTime() {
		channel.advanceTimeBy(NetworkConfig.CLIENT_AUTH_TIMEOUT_SECONDS - 1, TimeUnit.SECONDS);
		channel.runScheduledPendingTasks();
		assertTrue(channel.isOpen());
		channel.advanceTimeBy(1, TimeUnit.SECONDS);
		channel.runScheduledPendingTasks();
		assertFalse(channel.isOpen());
	}

	@Test
	public void staysOpenAfterAuthentication() {
		connection.setState(AionConnection.State.AUTHED);
		channel.advanceTimeBy(NetworkConfig.CLIENT_AUTH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
		channel.runScheduledPendingTasks();
		assertTrue(channel.isOpen());
	}
}
