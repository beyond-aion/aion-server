package com.aionemu.commons.network.packet;

import java.util.function.ToIntFunction;

/**
 * Basic superclass for packets.
 * <p/>
 * Created on: 29.06.2009 17:59:25
 * 
 * @author Aquanox
 */
public abstract class BasePacket {

	private final int opcode;

	protected BasePacket(ToIntFunction<Class<?>> opcodeLookup) {
		this.opcode = opcodeLookup.applyAsInt(getClass());
	}

	public int getOpcode() {
		return opcode;
	}

	public final String getPacketName() {
		return getClass().getSimpleName();
	}

	public String toFormattedPacketNameString() {
		return toFormattedPacketNameString(getOpcode(), getPacketName());
	}

	public static String toFormattedPacketNameString(int opcode, String packetName) {
		return "[%03d] %s".formatted(opcode, packetName);
	}

	@Override
	public String toString() {
		return toFormattedPacketNameString();
	}
}
