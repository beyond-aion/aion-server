package com.aionemu.chatserver.network.aion;

import com.aionemu.chatserver.network.aion.AionConnection.State;
import com.aionemu.chatserver.network.aion.clientpackets.*;
import com.aionemu.commons.network.packet.ClientPacketFactory;

import io.netty.buffer.ByteBuf;

/**
 * @author ATracer
 */
public class ClientPacketHandler extends ClientPacketFactory<AionConnection, AionClientPacket> {

	private static final ClientPacketHandler INSTANCE = new ClientPacketHandler();

	private ClientPacketHandler() {
		super(4);
		register(0x0012, CM_CHANNEL_LEAVE.class, State.AUTHED); // C2S_LEAVE_CHANNEL (ccLeaveChannel)
		register(0x0018, CM_CHANNEL_MESSAGE.class, State.AUTHED); // C2S_CHANNEL_CHATTING (ccChannelChat)
		register(0x002C, CM_PLAYER_INFO.class, State.AUTHED); // C2S_SET_USER_GAME_INFO (ccSetChatGameInfo)
		// register(0x002F, ); // C2S_CHANNEL_CHATTING_EX not in 4.8 client
		register(0x00FF, CM_PING.class, State.CONNECTED, State.AUTHED); // KeepAlive may come before login
		// register(0x4003, ); // C2S_GET_CHAT_ID_FROM_GLOBAL no sender in 4.8 client (only matched by S2C 0x4004)
		register(0x4005, CM_PLAYER_AUTH.class, State.CONNECTED); // C2S_SIGNATURE_LOGIN (ccSignatureLogin)
		// register(0x4006, ); // C2S_NP_LOGIN send path present, no caller in 4.8 client
		// register(0x4007, ); // Web logout not in 4.8 client
		register(0x400B, CM_CHANNEL_CREATE.class, State.AUTHED); // C2S_CREATE_CHANNEL (ccCreateChannel)
		register(0x400D, CM_CHANNEL_JOIN.class, State.AUTHED); // C2S_JOIN_CHANNEL (ccJoinChannel)
		register(0x4010, CM_CHANNEL_REQUEST.class, State.AUTHED); // C2S_JOIN_OPEN_CHANNEL (ccJoinOpenChannel)
		// register(0x4014, ); // Get channel member not in 4.8 client (ccGetChannelMemberList reads local cache)
		// register(0x4016, ); // Get channel banned member not in 4.8 client (ccGetBannedChannelMemberList reads local cache)
		// register(0x401B, ); // C2S_BAN_FROM_CHANNEL (ccBanChannelMember)
		// register(0x4020, ); // C2S_UNBAN_FROM_CHANNEL (ccUnbanChannelMember)
		// register(0x4022, ); // C2S_SEARCH_CHANNEL no sender in 4.8 client (only matched by S2C 0x4023)
		// register(0x4024, ); // C2S_CHANGE_CHANNEL_OPERATOR (ccChannelHostPromote)
		// register(0x4027, ); // C2S_CHANGE_CHANNEL_PROPERTY (ccSetChannelProperty)
		// register(0x402A, ); // C2S_GET_USER_GAME_INFO (ccGetChatGameInfo)
		// register(0x402D, ); // C2S_GET_CHAT_SERVER_ADDR no sender in 4.8 client (only matched by S2C 0x402E)
		register(0x4030, CM_CHAT_INI.class, State.CONNECTED); // C2S_VERSION_INFO
		// register(0x4032, ); // Create and join channel not in 4.8 client
		// register(0x4901, ); // C2S_ACTIVATE_VOICECHAT (ccActivateVoiceChat)
		// register(0x4904, ); // C2S_DEACTIVATE_VOICECHAT (ccDeactivateVoiceChat)
		// register(0x4907, ); // C2S_START_VOICECHAT (ccStartVoiceChat)
		// register(0x4910, ); // C2S_STOP_VOICECHAT (ccStopVoiceChat)
		// register(0x4913, ); // C2S_MUTE_USER (ccMuteVoiceChatMember)
		// register(0x4916, ); // C2S_UNMUTE_USER (ccUnmuteVoiceChatMember)
		// register(0x4919, ); // C2S_CHANGE_VOICECHAT_PROPERTY no sender in 4.8 client (only matched by S2C 0x4920)
	}

	@Override
	protected int readOpcode(ByteBuf data) {
		int opcode = data.readUnsignedShortLE();
		data.skipBytes(2); // sequence number, which the client counts from the start value in SM_PLAYER_AUTH_RESPONSE (not checked)
		return opcode;
	}

	public static AionClientPacket handle(ByteBuf buf, AionConnection connection) {
		return INSTANCE.createPacket(buf, connection);
	}
}
