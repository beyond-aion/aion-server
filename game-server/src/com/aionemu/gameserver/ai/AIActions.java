package com.aionemu.gameserver.ai;

import java.util.Collection;

import com.aionemu.gameserver.controllers.observer.DialogObserver;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.player.RequestResponseHandler;
import com.aionemu.gameserver.network.aion.serverpackets.SM_QUESTION_WINDOW;
import com.aionemu.gameserver.services.RespawnService;
import com.aionemu.gameserver.services.drop.DropRegistrationService;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;

/**
 * Here will be placed some common AI actions. These methods have access to AI's owner
 * 
 * @author ATracer
 */
public class AIActions {

	/**
	 * Despawn and delete owner
	 */
	public static void deleteOwner(AbstractAI<? extends Creature> ai) {
		ai.getOwner().getController().delete();
	}

	/**
	 * AI's owner will die
	 */
	public static void die(AbstractAI<? extends Creature> ai) {
		ai.getOwner().getController().die(ai.getOwner());
	}

	/**
	 * AI's owner will die from specified attacker
	 */
	public static void die(AbstractAI<? extends Creature> ai, Creature attacker) {
		ai.getOwner().getController().die(attacker);
	}

	/**
	 * Use skill or add intention to use (will be implemented later)
	 */
	public static void useSkill(AbstractAI<? extends Creature> ai, int skillId, int level) {
		ai.getOwner().getController().useSkill(skillId, level);
	}

	public static void useSkill(AbstractAI<? extends Creature> ai, int skillId) {
		ai.getOwner().getController().useSkill(skillId);
	}

	public static void targetSelf(AbstractAI<? extends Creature> ai) {
		ai.getOwner().setTarget(ai.getOwner());
	}

	public static void targetCreature(AbstractAI<? extends Creature> ai, Creature target) {
		ai.getOwner().setTarget(target);
	}

	public static void handleUseItemFinish(AbstractAI<? extends Creature> ai, Player player) {
		ai.getPosition().getWorldMapInstance().getInstanceHandler().handleUseItemFinish(player, ((Npc) ai.getOwner()));
	}

	public static void registerDrop(AbstractAI<? extends Creature> ai, Player player, Collection<Player> registeredPlayers) {
		DropRegistrationService.getInstance().registerDrop((Npc) ai.getOwner(), player, registeredPlayers);
	}

	public static void scheduleRespawn(AbstractAI<? extends Creature> ai) {
		RespawnService.scheduleRespawn(ai.getOwner());
	}

	/**
	 * Add RequestResponseHandler to player, valid within the AI owner's talk distance + 6m buffer (client will auto decline when walking out of range).
	 */
	public static void addRequest(AbstractAI<? extends Creature> ai, Player player, int requestId, AIRequest request, Object... requestParams) {
		int range = ai.getOwner().getObjectTemplate().getTalkDistance();
		range += 6; // retail adds a 6m buffer for most NPCs, so walking slightly past the template talk distance doesn't close the window
		addRequest(ai, player, requestId, range, request, requestParams);
	}

	/**
	 * Add RequestResponseHandler to player, valid in the given range around the AI owner (client will auto decline when walking out of range).
	 * For special windows like for artifact activation, this parameter instead controls the reuse cooldown.
	 */
	public static void addRequest(AbstractAI<? extends Creature> ai, Player player, int requestId, int rangeOrCooldownSeconds, AIRequest request,
		Object... requestParams) {
		DialogObserver observer = rangeOrCooldownSeconds <= 0 ? null : new DialogObserver(ai.getOwner(), player, rangeOrCooldownSeconds) {

			@Override
			public void tooFar() {
				responder.getObserveController().removeObserver(this);
				if (responder.getResponseRequester().remove(requestId))
					request.denyRequest(requester, responder);
			}
		};
		boolean requested = player.getResponseRequester().putRequest(requestId, new RequestResponseHandler<Creature>(ai.getOwner()) {

			@Override
			public void denyRequest(Creature requester, Player responder) {
				if (observer != null)
					responder.getObserveController().removeObserver(observer);
				request.denyRequest(requester, responder);
			}

			@Override
			public void acceptRequest(Creature requester, Player responder) {
				if (observer != null)
					responder.getObserveController().removeObserver(observer);
				if (responder.isDead() || rangeOrCooldownSeconds > 0 && !PositionUtil.isInTalkRange(responder, requester, rangeOrCooldownSeconds)) {
					request.denyRequest(requester, responder);
					return;
				}
				request.acceptRequest(requester, responder, requestId);
			}
		});

		if (requested) {
			if (observer != null)
				player.getObserveController().addObserver(observer);
			PacketSendUtility.sendPacket(player, new SM_QUESTION_WINDOW(requestId, ai.getObjectId(), rangeOrCooldownSeconds, requestParams));
		}
	}
}
