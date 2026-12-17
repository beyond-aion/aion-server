package com.aionemu.gameserver.services.player;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.configs.main.LoggingConfig;
import com.aionemu.gameserver.configs.main.SecurityConfig;
import com.aionemu.gameserver.model.ChatType;
import com.aionemu.gameserver.model.gameobjects.player.Player;

/**
 * @author Source, Neon
 */
public class PlayerChatService {

	private static final Logger playerLog = LoggerFactory.getLogger("CHAT_LOG");
	private static final Logger gmLog = LoggerFactory.getLogger("ADMINAUDIT_LOG");

	public static boolean isFlooding(Player player) {
		player.setLastMessageTime();
		return player.floodMsgCount() > SecurityConfig.FLOOD_MSG;
	}

	public static void logWhisper(Player sender, Player receiver, String message) {
		logMessage(sender, ChatType.WHISPER, message, receiver);
	}

	public static void logMegaphone(Player sender, String message) {
		if (LoggingConfig.LOG_GENERAL_CHATS)
			playerLog.info("[MEGAPHONE] - [{}]({}): {}", sender.getName(), sender.getRace(), message);
	}

	public static void logMessage(Player sender, ChatType type, String message) {
		logMessage(sender, type, message, null);
	}

	private static void logMessage(Player sender, ChatType type, String message, Player receiver) {
		Logger log;
		// GM whispers are audited even when private chat logging is off.
		if (type == ChatType.WHISPER && LoggingConfig.LOG_GMAUDIT && (sender.isStaff() || receiver != null && receiver.isStaff()))
			log = gmLog;
		else if (type == ChatType.WHISPER || type == ChatType.LEGION ? LoggingConfig.LOG_PRIVATE_CHATS : LoggingConfig.LOG_GENERAL_CHATS)
			log = playerLog;
		else
			return;

		switch (type) {
			case WHISPER -> log.info("[{}] - [{}]>[{}]: {}", type, sender.getName(), receiver == null ? "" : receiver.getName(), message);
			case GROUP, ALLIANCE, GROUP_LEADER, LEAGUE, LEAGUE_ALERT ->
				log.info("[{}] <{}> - [{}]: {}", type, sender.getCurrentTeamId(), sender.getName(), message);
			case LEGION -> {
				if (sender.isLegionMember())
					log.info("[{}] <{}> - [{}]: {}", type, sender.getLegion().getName(), sender.getName(), message);
			}
			default -> log.info("[{}] - [{}]({}): {}", type, sender.getName(), sender.getRace(), message);
		}
	}
}
