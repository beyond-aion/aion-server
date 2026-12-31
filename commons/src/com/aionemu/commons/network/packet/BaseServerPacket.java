package com.aionemu.commons.network.packet;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.netty.buffer.ByteBuf;

/**
 * Base class for every Server Packet
 *
 * @author -Nemesiss-
 */
public abstract class BaseServerPacket<C> extends BasePacket {

	private static final Map<Class<? extends BaseServerPacket<?>>, Integer> opcodes = new ConcurrentHashMap<>();
	private static final Map<Class<?>, Set<Integer>> registeredOpcodesByProtocol = new HashMap<>();

	/**
	 * Buffer this packet is being written to. It is only set while the packet is being written.
	 */
	protected ByteBuf buf;

	/**
	 * Constructs a new server packet, looking up its opcode by class (registered via {@link #register(int, Class)}).
	 */
	protected BaseServerPacket() {
		super(BaseServerPacket::getOpcode);
	}

	private static int getOpcode(Class<?> packetClass) {
		Integer opcode = opcodes.get(packetClass);
		if (opcode == null)
			throw new IllegalArgumentException("There is no opcode for " + packetClass + " registered");
		return opcode;
	}

	private static Class<?> protocolRoot(Class<?> packetClass) {
		Class<?> root = packetClass;
		while (root.getSuperclass() != null && root.getSuperclass() != BaseServerPacket.class)
			root = root.getSuperclass();
		return root;
	}

	protected static synchronized void register(int opcode, Class<? extends BaseServerPacket<?>> packetClass) {
		if (opcodes.containsKey(packetClass))
			throw new IllegalArgumentException(packetClass + " is already registered");
		if (!registeredOpcodesByProtocol.computeIfAbsent(protocolRoot(packetClass), _ -> new HashSet<>()).add(opcode))
			throw new IllegalArgumentException("Opcode " + opcode + " is already registered");
		opcodes.put(packetClass, opcode);
	}

	/**
	 * Called on the thread that sends the packet, before it is queued for the I/O threads. Can be called multiple times, by several threads.
	 */
	public void prepare() {
	}

	/**
	 * Write this packet data for given connection to the end of the buffer, including its size header and opcode. The same packet instance can be
	 * sent to several connections, whose I/O threads may differ, so it is written by one thread at a time.
	 */
	public synchronized void write(C con, ByteBuf buffer) {
		buf = buffer;
		try {
			int start = buf.writerIndex();
			buf.writeShortLE(0);
			writeOpcode();
			writeImpl(con);
			buf.setShortLE(start, buf.writerIndex() - start);
		} finally {
			buf = null;
		}
	}

	protected void writeOpcode() {
		writeC(getOpcode());
	}

	protected void writeImpl(C con) {
	}

	protected final void writeD(int value) {
		buf.writeIntLE(value);
	}

	protected final void writeH(int value) {
		buf.writeShortLE(value);
	}

	protected final void writeC(int value) {
		buf.writeByte(value);
	}

	protected final void writeC(byte value) {
		buf.writeByte(value);
	}

	protected final void writeDF(double value) {
		buf.writeDoubleLE(value);
	}

	protected final void writeF(float value) {
		buf.writeFloatLE(value);
	}

	protected final void writeQ(long value) {
		buf.writeLongLE(value);
	}

	protected final void writeS(String text) {
		if (text != null) {
			final int len = text.length();
			for (int i = 0; i < len; i++)
				buf.writeShortLE(text.charAt(i));
		}
		buf.writeShortLE(0);
	}

	protected final void writeB(byte[] data) {
		buf.writeBytes(data);
	}
}
