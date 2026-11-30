package com.aionemu.chatserver.network.aion.serverpackets;

import com.aionemu.chatserver.model.channel.Channel;
import com.aionemu.chatserver.network.aion.AionConnection;
import com.aionemu.chatserver.network.aion.AionServerPacket;

/**
 * @author ATracer
 */
public class SM_CHANNEL_RESPONSE extends AionServerPacket {

	private final int channelId;
	private final int channelRequestId;

	public SM_CHANNEL_RESPONSE(Channel channel, int channelRequestId) {
		this.channelId = channel.getChannelId();
		this.channelRequestId = channelRequestId;
	}

	@Override
	protected void writeImpl(AionConnection connection) {
		writeD(channelRequestId);
		writeH(0); // result
		writeD(channelId);
	}
}
