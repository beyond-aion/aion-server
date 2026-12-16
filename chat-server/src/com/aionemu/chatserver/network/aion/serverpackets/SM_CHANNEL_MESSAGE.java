package com.aionemu.chatserver.network.aion.serverpackets;

import com.aionemu.chatserver.model.message.Message;
import com.aionemu.chatserver.network.aion.AionConnection;
import com.aionemu.chatserver.network.aion.AionServerPacket;

/**
 * @author ATracer
 */
public class SM_CHANNEL_MESSAGE extends AionServerPacket {

	private final Message message;

	public SM_CHANNEL_MESSAGE(Message message) {
		this.message = message;
	}

	@Override
	protected void writeImpl(AionConnection connection) {
		writeQ(Integer.toUnsignedLong(connection.getChatClient().getClientId())); // recipient
		writeD(message.getChannel().getChannelId());
		writeQ(Integer.toUnsignedLong(message.getSender().getClientId()));
		writeC(0); // user type
		byte[] senderIdentifier = message.getSender().getIdentifier(); // read once, the sender may log in again meanwhile
		writeH(senderIdentifier.length / 2);
		writeB(senderIdentifier);
		writeH(message.size() / 2);
		writeB(message.getText());
	}
}
