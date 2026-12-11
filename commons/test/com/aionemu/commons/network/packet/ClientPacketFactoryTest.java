package com.aionemu.commons.network.packet;

import static org.junit.jupiter.api.Assertions.*;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.aionemu.commons.network.netty.NettyConnection;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.embedded.EmbeddedChannel;

public class ClientPacketFactoryTest {

	private enum State {
		CONNECTED,
		AUTHED
	}

	private static class TestConnection extends NettyConnection<BaseServerPacket<?>, State> {

		TestConnection(Channel channel) {
			super(channel, Runnable::run, State.CONNECTED);
		}

		@Override
		protected BaseClientPacket<?> createPacket(ByteBuf data) {
			return null;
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

	public static class ConnectedPacket extends BaseClientPacket<TestConnection> {

		@Override
		protected void readImpl() {
		}

		@Override
		protected void runImpl() {
		}
	}

	public static class MultiStatePacket extends BaseClientPacket<TestConnection> {

		@Override
		protected void readImpl() {
		}

		@Override
		protected void runImpl() {
		}
	}

	public static class AuthedPacket extends BaseClientPacket<TestConnection> {

		@Override
		protected void readImpl() {
		}

		@Override
		protected void runImpl() {
		}
	}

	public static class UnregisteredPacket extends BaseClientPacket<TestConnection> {

		@Override
		protected void readImpl() {
		}

		@Override
		protected void runImpl() {
		}
	}

	public static class NoDefaultConstructorPacket extends BaseClientPacket<TestConnection> {

		public NoDefaultConstructorPacket(int ignored) {
		}

		@Override
		protected void readImpl() {
		}

		@Override
		protected void runImpl() {
		}
	}

	private static class TestFactory extends ClientPacketFactory<TestConnection, BaseClientPacket<TestConnection>> {

		final AtomicInteger invalidCount = new AtomicInteger();

		TestFactory() {
			super(2);
			register(1, ConnectedPacket.class, State.CONNECTED);
			register(2, MultiStatePacket.class, State.CONNECTED, State.AUTHED);
			register(3, AuthedPacket.class, State.AUTHED);
		}

		@Override
		protected int readOpcode(ByteBuf data) {
			int opcode = data.readUnsignedByte();
			data.skipBytes(1); // second header byte
			return opcode;
		}

		@Override
		protected void logInvalidPacket(TestConnection client, Class<? extends BaseClientPacket<TestConnection>> packetClass) {
			invalidCount.incrementAndGet();
			super.logInvalidPacket(client, packetClass);
		}
	}

	private static EmbeddedChannel newChannel() {
		InetSocketAddress address = new InetSocketAddress("127.0.0.1", 50000);
		return new EmbeddedChannel() {

			@Override
			protected SocketAddress remoteAddress0() {
				return address;
			}
		};
	}

	@Test
	public void instantiatesRegisteredPackets() {
		TestFactory factory = new TestFactory();
		EmbeddedChannel channel = newChannel();
		TestConnection conn = new TestConnection(channel);
		try {
			BaseClientPacket<TestConnection> p1 = factory.createPacket(Unpooled.wrappedBuffer(new byte[] { 0x01, 0x00 }), conn);
			assertInstanceOf(ConnectedPacket.class, p1);
			assertSame(conn, p1.getConnection());
			assertEquals(0x01, p1.getOpcode());
			assertTrue(p1.isValid());
			conn.setState(State.AUTHED);
			assertFalse(p1.isValid());

			conn.setState(State.CONNECTED);
			BaseClientPacket<TestConnection> p2 = factory.createPacket(Unpooled.wrappedBuffer(new byte[] { 0x02, 0x00 }), conn);
			assertInstanceOf(MultiStatePacket.class, p2);
			assertEquals(0x02, p2.getOpcode());
			assertTrue(p2.isValid());
			conn.setState(State.AUTHED);
			assertTrue(p2.isValid());

			conn.setState(State.AUTHED);
			BaseClientPacket<TestConnection> p3 = factory.createPacket(Unpooled.wrappedBuffer(new byte[] { 0x03, 0x00 }), conn);
			assertInstanceOf(AuthedPacket.class, p3);
			assertSame(conn, p3.getConnection());
			assertEquals(0x03, p3.getOpcode());
			assertTrue(p3.isValid());
			conn.setState(State.CONNECTED);
			assertFalse(p3.isValid());
		} finally {
			channel.finishAndReleaseAll();
		}
	}

	@Test
	public void rejectsInvalidStateAndUnknownOpcode() {
		TestFactory factory = new TestFactory();
		EmbeddedChannel channel = newChannel();
		TestConnection conn = new TestConnection(channel);
		try {
			assertNull(factory.createPacket(Unpooled.wrappedBuffer(new byte[] { 0x03, 0x00 }), conn));
			assertEquals(1, factory.invalidCount.get());
			assertTrue(channel.isOpen());

			assertNull(factory.createPacket(Unpooled.wrappedBuffer(new byte[] { 0x7F, 0x00, 0x11, 0x22 }), conn));
			assertEquals(1, factory.invalidCount.get());
			assertTrue(channel.isOpen());

			for (int i = 0; i < 3; i++)
				assertTrue(factory.shouldLogUnknownOrInvalidPacket(null, conn), "unknown or invalid packets within rate limit should be logged");
			assertFalse(factory.shouldLogUnknownOrInvalidPacket(null, conn), "unknown or invalid packets beyond 5 per second should be rate-limited");
		} finally {
			channel.finishAndReleaseAll();
		}
	}

	@Test
	public void closesConnectionOnIncompleteHeader() {
		TestFactory factory = new TestFactory();
		EmbeddedChannel channel = newChannel();
		TestConnection conn = new TestConnection(channel);
		try {
			assertNull(factory.createPacket(Unpooled.wrappedBuffer(new byte[] { 0x01 }), conn));
			assertFalse(channel.isOpen());
		} finally {
			channel.finishAndReleaseAll();
		}
	}

	@Test
	public void rejectsDuplicateOpcodeRegistration() {
		assertThrows(IllegalArgumentException.class, () -> new ClientPacketFactory<TestConnection, BaseClientPacket<TestConnection>>() {

			{
				register(0x01, ConnectedPacket.class, State.CONNECTED);
				register(0x01, ConnectedPacket.class, State.AUTHED);
			}
		});
	}

	@Test
	public void rejectsConflictingPacketClassRegistration() {
		new TestFactory();
		assertThrows(IllegalArgumentException.class, () -> new ClientPacketFactory<TestConnection, BaseClientPacket<TestConnection>>() {

			{
				register(0x09, ConnectedPacket.class, State.CONNECTED);
			}
		});
	}

	@Test
	public void rejectsPacketWithoutPublicNoArgConstructor() {
		assertThrows(IllegalStateException.class, () -> new ClientPacketFactory<TestConnection, BaseClientPacket<TestConnection>>() {

			{
				register(0x0A, NoDefaultConstructorPacket.class, State.CONNECTED);
			}
		});
	}

	@Test
	public void rejectsUnregisteredPacketInstantiation() {
		assertThrows(IllegalArgumentException.class, UnregisteredPacket::new);
	}
}
