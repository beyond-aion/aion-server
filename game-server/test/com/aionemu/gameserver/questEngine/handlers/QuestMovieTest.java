package com.aionemu.gameserver.questEngine.handlers;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.model.templates.quest.QuestTarget;
import com.aionemu.gameserver.network.aion.serverpackets.SM_PLAY_MOVIE.ShareMode;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;

class QuestMovieTest {

	@Test
	void matchesTheWholeProgressWordAndStatusButNotTheRewardBranch() {
		QuestState source = new QuestState(14042, QuestStatus.START);
		QuestState member = new QuestState(14042, QuestStatus.START);
		source.setQuestVar(3);
		member.setQuestVar(3);
		member.setBranch(2);
		assertTrue(QuestMovie.sameProgress(source, member));
		assertFalse(QuestMovie.sameProgress(source, null));
		member.setQuestVarById(5, 1);
		assertFalse(QuestMovie.sameProgress(source, member));
		source.setQuestVarById(5, 1);
		assertTrue(QuestMovie.sameProgress(source, member));
		source.setStatus(QuestStatus.REWARD);
		assertFalse(QuestMovie.sameProgress(source, member));
	}

	@Test
	void questShareResolvesTheAudienceWithoutBroadcastingToTheEntireArea() {
		assertEquals(ShareMode.GROUP, QuestMovie.audienceFor(QuestTarget.NONE));
		assertEquals(ShareMode.ALLIANCE, QuestMovie.audienceFor(QuestTarget.ALLIANCE));
		assertEquals(ShareMode.LEAGUE, QuestMovie.audienceFor(QuestTarget.LEAGUE));
		assertEquals(ShareMode.SELF, QuestMovie.audienceFor(QuestTarget.AREA));
		assertEquals(6, ShareMode.QUEST_SHARE.getId());
	}

	@Test
	void allianceMoviesUsePartyRangeEvenThoughQuestOffersReachFarther() {
		assertEquals(50, QuestMovie.range(ShareMode.GROUP));
		assertEquals(50, QuestMovie.range(ShareMode.ALLIANCE));
		assertEquals(200, QuestMovie.range(ShareMode.LEAGUE));
	}
}
