package com.aionemu.gameserver.controllers;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.FutureTask;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.model.TaskId;

class NpcQuestEventTest {

	@Test
	void expiredEscortCannotCancelAReplacementFollowTask() {
		var player = new PlayerController();
		var first = new FutureTask<>(() -> true);
		var second = new FutureTask<>(() -> true);
		player.addTask(TaskId.QUEST_FOLLOW, first);
		player.addTask(TaskId.QUEST_FOLLOW, second);
		assertFalse(player.cancelTaskIfPresent(TaskId.QUEST_FOLLOW, first));
		assertSame(second, player.getTask(TaskId.QUEST_FOLLOW));
		assertFalse(second.isCancelled());
		assertTrue(player.cancelTaskIfPresent(TaskId.QUEST_FOLLOW, second));
		assertTrue(second.isCancelled());
	}

	@Test
	void concurrentHitsAndTeamCreditClaimEachEncounterOnlyOnce() {
		var boss = new NpcController();
		long claims = IntStream.range(0, 32).parallel().filter(i -> boss.claimQuestEvent(24030)).count();
		assertEquals(1, claims);
		assertFalse(boss.claimQuestEvent(24030));
		assertTrue(boss.claimQuestEvent(2099));
		assertTrue(new NpcController().claimQuestEvent(24030));
	}

	@Test
	void escortOwnerLatchAndTalkFlagArePerNpc() {
		var controller = new NpcController();
		assertTrue(controller.claimQuestOwner(42));
		assertFalse(controller.claimQuestOwner(43));
		assertEquals(42, controller.getQuestOwnerId());
		assertFalse(controller.releaseQuestOwner(43));
		assertTrue(controller.releaseQuestOwner(42));
		assertTrue(controller.claimQuestOwner(43));
		controller.disableTalk();
		assertTrue(controller.isTalkDisabled());
		controller.enableTalk();
		assertFalse(controller.isTalkDisabled());
	}

	@Test
	void concurrentEscortOwnerClaimsHaveOneWinner() {
		var controller = new NpcController();
		long winners = IntStream.range(1, 33).parallel().filter(controller::claimQuestOwner).count();
		assertEquals(1, winners);
		assertFalse(controller.claimQuestOwner(99));
	}
}
