package com.aionemu.gameserver.network.aion;

import com.aionemu.commons.network.packet.BaseClientPacket;

/**
 * Base class for every Aion -> GS Client Packet
 * 
 * @author -Nemesiss-
 */
public abstract class AionClientPacket extends BaseClientPacket<AionConnection> {

	/**
	 * Reads a fixed size string from the buffer, omitting not present trailing characters for the return value.
	 */
	protected final String readS(int characterCount) {
		String string = readS(); // read byte length = characters * 2 + 2
		if (string.length() < characterCount)
			readB((characterCount - string.length()) * 2);
		return string;
	}
}
