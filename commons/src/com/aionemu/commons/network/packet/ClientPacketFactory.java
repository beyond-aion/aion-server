package com.aionemu.commons.network.packet;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.commons.network.netty.NettyConnection;
import com.aionemu.commons.utils.NetworkUtils;

import io.netty.buffer.ByteBuf;

/**
 * Base factory for creating client packets from incoming buffers, validating their connection state and logging invalid or unknown packets.
 */
public abstract class ClientPacketFactory<C extends NettyConnection<?, ?>, P extends BaseClientPacket<C>> {

	private static final int MAX_UNKNOWN_OR_INVALID_PACKET_LOGS_PER_SECOND = 5;

	protected final Logger log = LoggerFactory.getLogger(getClass());
	private final Map<Integer, Constructor<? extends P>> packets = new HashMap<>();
	private final int minHeaderSize;
	private long unknownOrInvalidPacketLogWindowStartNanos = System.nanoTime() - 1_000_000_000L;
	private int unknownOrInvalidPacketLogCount;

	protected ClientPacketFactory() {
		this(1);
	}

	protected ClientPacketFactory(int minHeaderSize) {
		this.minHeaderSize = minHeaderSize;
	}

	@SafeVarargs
	protected final <S extends Enum<S>, T extends P> void register(int opcode, Class<T> packetClass, S state, S... otherStates) {
		if (packets.containsKey(opcode))
			throw new IllegalArgumentException("Duplicate packet opcode " + opcode + " for " + packetClass.getSimpleName());
		@SuppressWarnings("varargs")
		Set<S> validStates = EnumSet.of(state, otherStates);
		Constructor<T> constructor = resolveConstructor(packetClass);
		BaseClientPacket.register(opcode, packetClass, validStates);
		packets.put(opcode, constructor);
	}

	public final P createPacket(ByteBuf data, C client) {
		if (data.readableBytes() < minHeaderSize) {
			logIncompletePacket(data, client);
			client.close();
			return null;
		}
		int opcode = readOpcode(data);
		Constructor<? extends P> constructor = packets.get(opcode);
		if (constructor == null) {
			logUnknownPacket(client, opcode, data);
			return null;
		}
		Class<? extends P> packetClass = constructor.getDeclaringClass();
		if (!BaseClientPacket.isValid(packetClass, client)) {
			logInvalidPacket(client, packetClass);
			return null;
		}
		return newPacket(constructor, client);
	}

	protected int readOpcode(ByteBuf data) {
		return data.readUnsignedByte();
	}

	protected void logIncompletePacket(ByteBuf data, C client) {
		if (!shouldLogUnknownOrInvalidPacket(null, client))
			return;
		log.warn("{} sent a packet of {} byte(s) without a complete header, disconnecting", client, data.readableBytes());
	}

	protected void logUnknownPacket(C client, int opcode, ByteBuf data) {
		if (!shouldLogUnknownOrInvalidPacket(null, client))
			return;
		if (data.isReadable()) {
			log.warn("{} sent packet with unknown opcode 0x{} ({} bytes):\n{}", client, "%X".formatted(opcode), data.readableBytes(),
				NetworkUtils.toHex(data, data.readerIndex(), data.writerIndex()));
		} else {
			log.warn("{} sent packet with unknown opcode 0x{} (0 bytes)", client, "%X".formatted(opcode));
		}
	}

	protected void logInvalidPacket(C client, Class<? extends P> packetClass) {
		if (!shouldLogUnknownOrInvalidPacket(packetClass, client))
			return;
		log.warn("{} sent {} but the connection's current state ({}) is invalid for this packet - packet won't be instantiated", client,
			packetClass.getSimpleName(), client.getState());
	}

	/**
	 * Rate-limits unknown and invalid packet logging to {@link #MAX_UNKNOWN_OR_INVALID_PACKET_LOGS_PER_SECOND} packets per second across all opcodes.
	 */
	protected synchronized boolean shouldLogUnknownOrInvalidPacket(Class<? extends P> packetClass, C client) {
		long now = System.nanoTime();
		if (now - unknownOrInvalidPacketLogWindowStartNanos >= 1_000_000_000L) {
			unknownOrInvalidPacketLogWindowStartNanos = now;
			unknownOrInvalidPacketLogCount = 1;
			return true;
		}
		if (unknownOrInvalidPacketLogCount < MAX_UNKNOWN_OR_INVALID_PACKET_LOGS_PER_SECOND) {
			unknownOrInvalidPacketLogCount++;
			return true;
		}
		return false;
	}

	private static <T extends BaseClientPacket<?>> Constructor<T> resolveConstructor(Class<T> packetClass) {
		try {
			return packetClass.getConstructor();
		} catch (NoSuchMethodException e) {
			throw new IllegalStateException("No public no-arg constructor found for packet " + packetClass.getName(), e);
		}
	}

	private P newPacket(Constructor<? extends P> constructor, C client) {
		try {
			P packet = constructor.newInstance();
			packet.setConnection(client);
			return packet;
		} catch (InstantiationException | IllegalAccessException | InvocationTargetException e) { // should never happen
			throw new InstantiationError("Couldn't instantiate packet " + constructor.getDeclaringClass().getSimpleName() + ": " + e);
		}
	}
}
