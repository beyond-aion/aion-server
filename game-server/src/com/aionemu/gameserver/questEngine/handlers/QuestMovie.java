package com.aionemu.gameserver.questEngine.handlers;

import java.util.List;

import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.templates.quest.QuestTarget;
import com.aionemu.gameserver.network.aion.serverpackets.SM_PLAY_MOVIE;
import com.aionemu.gameserver.network.aion.serverpackets.SM_PLAY_MOVIE.MovieType;
import com.aionemu.gameserver.network.aion.serverpackets.SM_PLAY_MOVIE.ShareMode;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.services.QuestService;
import com.aionemu.gameserver.utils.PacketSendUtility;

public final class QuestMovie {

	private QuestMovie() {
	}

	public static void play(QuestEnv env, int id, MovieType type, ShareMode mode) {
		play(env, id, type, mode, mode);
	}

	/** Only the initiating player should trigger the NPC's end-of-cutscene event. */
	public static void playWithGroup(QuestEnv env, int id) {
		play(env, id, MovieType.CUTSCENE, ShareMode.SELF, ShareMode.GROUP);
	}

	/** Without a party the personal showing is the first one that can start. */
	public static void playGroupFirst(QuestEnv env, int id) {
		play(env, id, MovieType.CUTSCENE, env.getPlayer().getPlayerGroup() == null ? ShareMode.SELF : ShareMode.GROUP);
	}

	private static void play(QuestEnv env, int id, MovieType type, ShareMode selfMode, ShareMode mode) {
		Player player = env.getPlayer();
		int questId = env.getQuestId();
		int objectId = env.getVisibleObject() == null ? 0 : env.getVisibleObject().getObjectId();
		PacketSendUtility.sendPacket(player, new SM_PLAY_MOVIE(type, objectId, questId, id, selfMode, true));
		if (mode == ShareMode.SELF)
			return;

		QuestState source = player.getQuestStateList().getQuestState(questId);
		if (source == null || !source.isActive())
			return;
		ShareMode audience = mode;
		if (mode == ShareMode.QUEST_SHARE) {
			var template = DataManager.QUEST_DATA.getQuestById(questId);
			if (template == null)
				return;
			audience = audienceFor(template.getTarget());
		}
		// The client echoes the requested mode, even when the quest determines the audience.
		var packet = new SM_PLAY_MOVIE(type, objectId, questId, id, mode, true);
		for (Player member : members(player, audience)) {
			if (member == player)
				continue;
			if (QuestService.isInShareRange(player, member, range(audience)) && sameProgress(source, member.getQuestStateList().getQuestState(questId)))
				PacketSendUtility.sendPacket(member, packet);
		}
	}

	static ShareMode audienceFor(QuestTarget target) {
		return switch (target) {
			case NONE -> ShareMode.GROUP;
			case ALLIANCE -> ShareMode.ALLIANCE;
			case LEAGUE -> ShareMode.LEAGUE;
			case AREA -> ShareMode.SELF;
		};
	}

	static int range(ShareMode mode) {
		return mode == ShareMode.LEAGUE ? 200 : 50;
	}

	static boolean sameProgress(QuestState source, QuestState member) {
		return member != null && member.getStatus() == source.getStatus()
			&& member.getQuestVars().getQuestVars() == source.getQuestVars().getQuestVars();
	}

	private static List<Player> members(Player player, ShareMode mode) {
		if (mode == ShareMode.GROUP) {
			var group = player.getPlayerGroup();
			return group == null ? List.of() : group.getOnlineMembers();
		}
		var alliance = player.getPlayerAlliance();
		if (alliance != null) {
			if (mode == ShareMode.ALLIANCE)
				return alliance.getOnlineMembers();
			var league = alliance.getLeague();
			if (mode == ShareMode.LEAGUE && league != null)
				return league.getOnlineMembers();
		}
		return List.of();
	}
}
