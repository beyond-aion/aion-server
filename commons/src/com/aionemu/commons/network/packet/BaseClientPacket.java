package com.aionemu.commons.network.packet;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.commons.network.netty.NettyConnection;
import com.aionemu.commons.utils.NetworkUtils;

import io.netty.buffer.ByteBuf;

/**
 * Base class for every Client Packet
 *
 * @author -Nemesiss-
 * @param <T>
 *          connection - owner of this client packet.
 */
public abstract class BaseClientPacket<T extends NettyConnection<?, ?>> extends BasePacket implements Runnable {

	private static final Logger log = LoggerFactory.getLogger(BaseClientPacket.class);
	private static final Map<Class<? extends BaseClientPacket<?>>, PacketRegistration> registrations = new ConcurrentHashMap<>();
	// by class, since the servers' protocols share opcodes: a warning about one packet must not silence those of another
	private static final Set<Class<?>> partiallyReadPackets = ConcurrentHashMap.newKeySet();
	private static final Set<Class<?>> tooShortPackets = ConcurrentHashMap.newKeySet();
	/**
	 * Owner of this packet.
	 */
	private T client;
	/**
	 * Buffer that contains this packet data. It is only set while the packet is being read.
	 */
	protected ByteBuf buf;

	/**
	 * Constructs a new client packet, looking up its opcode by class (registered via {@link #register(int, Class, Set)}).
	 */
	protected BaseClientPacket() {
		super(BaseClientPacket::getOpcode);
	}

	/**
	 * Attach client connection to this packet.
	 *
	 * @param client
	 */
	public void setConnection(T client) {
		this.client = client;
	}

	/**
	 * This method reads data from a packet buffer. All data must be read in {@link #readImpl()}, the buffer is not available afterwards.
	 *
	 * @return <code>true</code> if reading was successful, otherwise <code>false</code>
	 */
	public final boolean read(ByteBuf buffer) {
		buf = buffer;
		int startPos = buf.readerIndex();
		try {
			readImpl();

			if (getRemainingBytes() > 0 && partiallyReadPackets.add(getClass()))
				log.warn("{} was not fully read! Last {} bytes were not read from buffer:\n{}", this, getRemainingBytes(),
					NetworkUtils.toHex(buf, startPos, buf.writerIndex()));

			return true;
		} catch (Exception ex) {
			if (ex.getClass() == IndexOutOfBoundsException.class) { // the buffer throws exactly this type when reading past the end of the packet
				if (tooShortPackets.add(getClass()))
					log.warn("{} from {} is shorter than expected:\n{}", this, client, NetworkUtils.toHex(buf, startPos, buf.writerIndex()));
				return false;
			}
			String msg = "Reading failed for packet " + this + ". Buffer Info";
			if (getRemainingBytes() > 0)
				msg += " (last " + getRemainingBytes() + " bytes were not read)";
			msg += ":\n" + NetworkUtils.toHex(buf, startPos, buf.writerIndex());
			log.error(msg, ex);
			return false;
		} finally {
			buf = null;
		}
	}

	/**
	 * Data reading implementation
	 */
	protected abstract void readImpl();

	/**
	 * @return number of bytes remaining in this packet buffer.
	 */
	public final int getRemainingBytes() {
		return buf.readableBytes();
	}

	/**
	 * Read int from this packet buffer.
	 *
	 * @return int
	 */
	protected final int readD() {
		return buf.readIntLE();
	}

	/**
	 * Read byte from this packet buffer.
	 *
	 * @return byte
	 */
	protected final byte readC() {
		return buf.readByte();
	}

	/**
	 * Read unsigned byte from this packet buffer.
	 *
	 * @return int
	 */
	protected final int readUC() {
		return buf.readUnsignedByte();
	}

	/**
	 * Read short from this packet buffer.
	 *
	 * @return short
	 */
	protected final short readH() {
		return buf.readShortLE();
	}

	/**
	 * Read unsigned short from this packet buffer.
	 *
	 * @return int
	 */
	protected final int readUH() {
		return buf.readUnsignedShortLE();
	}

	/**
	 * Read double from this packet buffer.
	 *
	 * @return double
	 */
	protected final double readDF() {
		return buf.readDoubleLE();
	}

	/**
	 * Read double from this packet buffer.
	 *
	 * @return double
	 */
	protected final float readF() {
		return buf.readFloatLE();
	}

	/**
	 * Read long from this packet buffer.
	 *
	 * @return long
	 */
	protected final long readQ() {
		return buf.readLongLE();
	}

	/**
	 * Read String from this packet buffer.
	 *
	 * @return String
	 */
	protected final String readS() {
		StringBuilder sb = new StringBuilder();
		char ch;
		while ((ch = (char) buf.readShortLE()) != 0)
			sb.append(ch);
		return sb.toString();
	}

	/**
	 * Read n bytes from this packet buffer, n = length.
	 *
	 * @param length
	 * @return byte[]
	 */
	protected final byte[] readB(int length) {
		if (length < 0 || length > buf.readableBytes())
			throw new IndexOutOfBoundsException("Can't read " + length + " bytes, only " + buf.readableBytes() + " are left");
		byte[] result = new byte[length];
		buf.readBytes(result);
		return result;
	}

	/**
	 * Checks that the rest of the packet can hold {@code count} entries of {@code bytesPerEntry} bytes each, so a forged count doesn't make
	 * the reader allocate for entries that aren't there.
	 */
	protected final int checkCount(int count, int bytesPerEntry) {
		if (count < 0 || count > buf.readableBytes() / bytesPerEntry)
			throw new IndexOutOfBoundsException("Can't read " + count + " entries of " + bytesPerEntry + " bytes, only " + buf.readableBytes()
				+ " bytes are left");
		return count;
	}

	/**
	 * Execute this packet action.
	 */
	protected abstract void runImpl();

	@Override
	public final void run() {
		try {
			if (isValid()) // run only if packet is still valid (connection state didn't change while queued)
				runImpl();
		} catch (Throwable e) {
			log.error("Could not execute {} from {}", this, client, e);
		}
	}

	/**
	 * Send new AionServerPacket to connection that is owner of this packet. This method is equivalent to: getConnection().sendPacket(msg);
	 */
	@SuppressWarnings("unchecked")
	protected final void sendPacket(BaseServerPacket<T> msg) {
		((NettyConnection<BaseServerPacket<T>, ?>) client).sendPacket(msg);
	}

	/**
	 * @return Connection that is owner of this packet.
	 */
	public final T getConnection() {
		return client;
	}

	/**
	 * @return True if packet is still valid for its connection and should be processed.
	 */
	@SuppressWarnings("unchecked")
	public final boolean isValid() {
		return isValid((Class<? extends BaseClientPacket<T>>) getClass(), client);
	}

	static <P extends BaseClientPacket<C>, C extends NettyConnection<?, ?>> boolean isValid(Class<? extends P> packetClass, C client) {
		return getRegistration(packetClass).validStates().contains(client.getState());
	}

	private static int getOpcode(Class<?> packetClass) {
		return getRegistration(packetClass).opcode();
	}

	protected static void register(int opcode, Class<? extends BaseClientPacket<?>> packetClass, Set<? extends Enum<?>> validStates) {
		PacketRegistration registration = new PacketRegistration(opcode, validStates);
		PacketRegistration existing = registrations.putIfAbsent(packetClass, registration);
		if (existing != null && !existing.equals(registration))
			throw new IllegalArgumentException(packetClass + " is already registered with " + existing);
	}

	private static PacketRegistration getRegistration(Class<?> packetClass) {
		PacketRegistration registration = registrations.get(packetClass);
		if (registration == null)
			throw new IllegalArgumentException(packetClass + " is not registered");
		return registration;
	}

	private record PacketRegistration(int opcode, Set<? extends Enum<?>> validStates) {}
}
