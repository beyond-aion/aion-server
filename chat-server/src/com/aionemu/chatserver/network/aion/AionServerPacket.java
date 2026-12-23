package com.aionemu.chatserver.network.aion;

import com.aionemu.chatserver.network.aion.serverpackets.SM_CHANNEL_MESSAGE;
import com.aionemu.chatserver.network.aion.serverpackets.SM_CHANNEL_RESPONSE;
import com.aionemu.chatserver.network.aion.serverpackets.SM_CHAT_INI;
import com.aionemu.chatserver.network.aion.serverpackets.SM_PLAYER_AUTH_RESPONSE;
import com.aionemu.commons.network.packet.BaseServerPacket;

/**
 * @author ATracer
 */
public abstract class AionServerPacket extends BaseServerPacket<AionConnection> {

	static {
		// register(0x0006, ); // S2C_KICK disconnects with CC_STATUS_DISCONECTED_BY_SERVER
		// register(0x000F, ); // S2C_JOINED_CHANNEL (ccJoinedChannelNotified)
		// register(0x0013, ); // S2C_LEFT_CHANNEL (ccLeftChannelNotified)
		// register(0x0019, ); // S2C_CHANNEL_CHATTING_FAILED (ccChannelChatFailedNotified)
		register(0x001A, SM_CHANNEL_MESSAGE.class); // S2C_CHANNEL_CHATTING (ccChannelChatNotified)
		// register(0x001D, ); // S2C_BANNED_FROM_CHANNEL (ccBannedChannelMemberNotified)
		// register(0x0026, ); // S2C_CHANNEL_OPERATOR_CHANGED (ccChannelHostPromotedNotified)
		// register(0x0029, ); // S2C_CHANNEL_PROPERTY_CHANGED (ccSetChannelPropertyNotified)
		// register(0x00FF, ); // KeepAlive no-op
		// register(0x0903, ); // S2C_VOICECHAT_ACTIVATED (ccActivatedVoiceChatNotified)
		// register(0x0906, ); // S2C_VOICECHAT_DEACTIVATED
		// register(0x0909, ); // S2C_VOICECHAT_STARTED (ccStartedVoiceChatNotified)
		// register(0x0912, ); // S2C_VOICECHAT_STOPPED (ccStoppedVoiceChatNotified)
		// register(0x0915, ); // S2C_USER_MUTED (ccMutedVoiceChatMemberNotified)
		// register(0x0918, ); // S2C_USER_UNMUTED (ccUnmutedVoiceChatMemberNotified)
		// register(0x0921, ); // S2C_VOICECHAT_PROPERTY_CHANGED
		// register(0x4001, ); // disconnects with CC_STATUS_DISCONECTED_BY_ERROR
		register(0x4002, SM_PLAYER_AUTH_RESPONSE.class); // S2C_LOGIN_RESULT (ccLoginResult)
		// register(0x4004, ); // S2C_GET_CHAT_ID_FROM_GLOBAL_RESULT
		// register(0x400C, ); // S2C_CREATE_CHANNEL_RESULT (ccCreateChannelResult)
		// register(0x400E, ); // S2C_JOIN_CHANNEL_RESULT (ccJoinChannelResult)
		register(0x4011, SM_CHANNEL_RESPONSE.class); // S2C_JOIN_OPEN_CHANNEL_RESULT (ccJoinOpenChannelResult)
		// register(0x4015, ); // S2C_GET_CHANNEL_MEMBER_LIST_RESULT no-op; ccGetChannelMemberListResult reads local cache
		// register(0x401C, ); // S2C_BAN_FROM_CHANNEL_RESULT (ccBanChannelMemberResult)
		// register(0x4021, ); // S2C_UNBAN_FROM_CHANNEL_RESULT (ccUnbanChannelMemberResult)
		// register(0x4023, ); // S2C_SEARCH_CHANNEL_RESULT
		// register(0x4025, ); // S2C_CHANGE_CHANNEL_OPERATOR_RESULT (ccChannelHostPromoteResult)
		// register(0x4028, ); // S2C_CHANGE_CHANNEL_PROPERTY_RESULT (ccSetChannelPropertyResult)
		// register(0x402B, ); // S2C_GET_USER_GAME_INFO_RESULT (ccGetChatGameInfoResult)
		// register(0x402E, ); // S2C_GET_CHAT_SERVER_ADDR_RESULT
		register(0x4031, SM_CHAT_INI.class); // S2C_VERSION_INFO_RESULT
		// register(0x4033, ); // S2C_CREATE_AND_JOIN_CHANNEL_RESULT not in 4.8 client
		// register(0x4035, ); // S2C_SPAMMER_REGIST_RESULT not in 4.8 client
		// register(0x4902, ); // S2C_ACTIVATE_VOICECHAT_RESULT (ccActivateVoiceChatResult)
		// register(0x4905, ); // S2C_DEACTIVATE_VOICECHAT_RESULT
		// register(0x4908, ); // S2C_START_VOICECHAT_RESULT (ccStartVoiceChatResult)
		// register(0x4911, ); // S2C_STOP_VOICECHAT_RESULT (ccStopVoiceChatResult)
		// register(0x4914, ); // S2C_MUTE_USER_RESULT (ccMuteVoiceChatMemberResult)
		// register(0x4917, ); // S2C_UNMUTE_USER_RESULT (ccUnmuteVoiceChatMemberResult)
		// register(0x4920, ); // S2C_CHANGE_VOICECHAT_PROPERTY_RESULT
	}

	@Override
	protected void writeOpcode() {
		writeH(getOpcode());
	}
}
