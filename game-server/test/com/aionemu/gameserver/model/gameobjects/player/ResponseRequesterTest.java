package com.aionemu.gameserver.model.gameobjects.player;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.model.gameobjects.Creature;

class ResponseRequesterTest {

	private final ResponseRequester requester = new ResponseRequester(null);
	private final List<String> answers = new ArrayList<>();

	private RequestResponseHandler<Creature> handler(String name) {
		return new RequestResponseHandler<>(null) {

			@Override
			public void acceptRequest(Creature requester, Player responder) {
				answers.add(name + " yes");
			}

			@Override
			public void denyRequest(Creature requester, Player responder) {
				answers.add(name + " no");
			}
		};
	}

	@Test
	void refusesASecondQuestionOfAnyType() {
		assertTrue(requester.putRequest(1, handler("group")));
		assertFalse(requester.putRequest(2, handler("duel")));
		assertFalse(requester.putRequest(1, handler("group again")));

		assertTrue(requester.respond(1, 1));
		assertEquals(List.of("group yes"), answers);
		assertFalse(requester.hasRequest());
		assertTrue(requester.putRequest(2, handler("duel")));
	}

	@Test
	void keepsTheQuestionWhenAnotherIdIsAnswered() {
		requester.putRequest(1, handler("group"));

		assertFalse(requester.respond(2, 1));
		assertFalse(requester.remove(2));
		assertTrue(requester.hasRequest());
		assertTrue(answers.isEmpty());
	}

	@Test
	void freesTheSlotBeforeTheHandlerRuns() {
		requester.putRequest(1, new RequestResponseHandler<Creature>(null) {

			@Override
			public void acceptRequest(Creature r, Player responder) {
				answers.add("next asked " + requester.putRequest(2, handler("next")));
			}
		});

		requester.respond(1, 1);
		assertEquals(List.of("next asked true"), answers);
	}

	@Test
	void removeAndDenyAllFreeTheSlot() {
		requester.putRequest(1, handler("group"));
		assertTrue(requester.remove(1));
		assertFalse(requester.hasRequest());
		assertTrue(answers.isEmpty());

		requester.putRequest(2, handler("duel"));
		requester.denyAll();
		assertEquals(List.of("duel no"), answers);
		assertFalse(requester.hasRequest());
	}
}
