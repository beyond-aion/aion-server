package com.aionemu.gameserver.services;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.configs.main.InstanceConfig;
import com.aionemu.gameserver.controllers.attack.AggroInfo;
import com.aionemu.gameserver.model.DuelResult;
import com.aionemu.gameserver.model.gameobjects.player.DeniedStatus;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.player.RequestResponseHandler;
import com.aionemu.gameserver.model.templates.zone.ZoneClassName;
import com.aionemu.gameserver.network.aion.serverpackets.*;
import com.aionemu.gameserver.services.player.PlayerService;
import com.aionemu.gameserver.skillengine.model.Skill;
import com.aionemu.gameserver.skillengine.model.SkillTargetSlot;
import com.aionemu.gameserver.taskmanager.tasks.CreatureMoveNotifier;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.world.World;
import com.aionemu.gameserver.world.zone.ZoneAttributes;
import com.aionemu.gameserver.world.zone.ZoneInstance;

/**
 * @author Simple, Sphinx, xTz
 */
public class DuelService {

	private static final Logger log = LoggerFactory.getLogger(DuelService.class);
	private static final int DUEL_START_DELAY_SECONDS = 3; // client countdown between accepting and the start of the fight
	private static final int DUEL_DURATION_SECONDS = 300;
	private static final float MAX_DUEL_DISTANCE = 25f;
	private final ConcurrentHashMap<Integer, Integer> duels = new ConcurrentHashMap<>();
	private final ConcurrentHashMap<Integer, Future<?>> duelTasks = new ConcurrentHashMap<>();

	public static DuelService getInstance() {
		return SingletonHolder.instance;
	}

	private DuelService() {
		log.info("DuelService initialized");
	}

	/**
	 * Send the duel request to the target
	 *
	 * @param requester
	 *          the player who requested the duel
	 * @param targetPlayer
	 *          the player who respond to duel request
	 */
	public void onDuelRequest(Player requester, Player targetPlayer) {
		if (targetPlayer == null || requester.equals(targetPlayer)) {
			PacketSendUtility.sendPacket(requester, SM_SYSTEM_MESSAGE.STR_DUEL_NO_USER_TO_REQUEST());
			return;
		}
		if (requester.isInInstance() && !InstanceConfig.INSTANCE_DUEL_ENABLE) {
			PacketSendUtility.sendPacket(requester, SM_SYSTEM_MESSAGE.STR_MSG_DUEL_CANT_IN_THIS_ZONE());
			return;
		}
		if (isDueling(requester)) {
			PacketSendUtility.sendPacket(requester, SM_SYSTEM_MESSAGE.STR_DUEL_YOU_ARE_IN_DUEL_ALREADY());
			return;
		}
		if (isDueling(targetPlayer)) {
			PacketSendUtility.sendPacket(requester, SM_SYSTEM_MESSAGE.STR_DUEL_PARTNER_IN_DUEL_ALREADY(targetPlayer.getName()));
			return;
		}
		if (targetPlayer.getPlayerSettings().isInDeniedStatus(DeniedStatus.DUEL)) {
			PacketSendUtility.sendPacket(requester, SM_SYSTEM_MESSAGE.STR_MSG_REJECTED_DUEL(targetPlayer.getName()));
			return;
		}
		if (requester.isDead() || targetPlayer.isDead() || !requester.canTarget(targetPlayer)) {
			PacketSendUtility.sendPacket(requester, SM_SYSTEM_MESSAGE.STR_DUEL_PARTNER_INVALID(targetPlayer.getName()));
			return;
		}
		if (!isInDuelZone(requester, targetPlayer)) {
			PacketSendUtility.sendPacket(requester, SM_SYSTEM_MESSAGE.STR_MSG_DUEL_CANT_IN_THIS_ZONE());
			return;
		}

		if (requester.getResponseRequester().hasRequest()) {
			PacketSendUtility.sendPacket(requester, SM_SYSTEM_MESSAGE.STR_DUEL_NOT_READY_TO_START_DUEL());
			return;
		}

		RequestResponseHandler<Player> rrh = new RequestResponseHandler<>(requester) {

			@Override
			public void denyRequest(Player requester, Player responder) {
				rejectDuelRequest(requester, responder);
			}

			@Override
			public void acceptRequest(Player requester, Player responder) {
				if (isDueling(requester)) {
					closeWithdrawQuestion(requester);
					PacketSendUtility.sendPacket(responder, SM_SYSTEM_MESSAGE.STR_DUEL_PARTNER_IN_DUEL_ALREADY(requester.getName()));
					return;
				}
				if (isDueling(responder))
					return;
				if (!PositionUtil.isInRange(requester, responder, MAX_DUEL_DISTANCE)) {
					closeWithdrawQuestion(requester);
					PacketSendUtility.sendPacket(requester, SM_SYSTEM_MESSAGE.STR_DUEL_PARTNER_TOO_FAR_FOR_START(responder.getName()));
					PacketSendUtility.sendPacket(responder, SM_SYSTEM_MESSAGE.STR_DUEL_PARTNER_TOO_FAR_FOR_START(requester.getName()));
					return;
				}
				startDuel(requester, responder);
			}
		};
		if (targetPlayer.getResponseRequester().putRequest(SM_QUESTION_WINDOW.STR_DUEL_DO_YOU_ACCEPT_REQUEST, rrh)) {
			PacketSendUtility.sendPacket(targetPlayer,
				new SM_QUESTION_WINDOW(SM_QUESTION_WINDOW.STR_DUEL_DO_YOU_ACCEPT_REQUEST, 0, 0, requester.getName()));
			PacketSendUtility.sendPacket(targetPlayer, SM_SYSTEM_MESSAGE.STR_DUEL_REQUESTED(requester.getName()));
			confirmDuelWith(requester, targetPlayer);
		} else {
			PacketSendUtility.sendPacket(requester, SM_SYSTEM_MESSAGE.STR_DUEL_CANT_REQUEST_WHEN_HE_IS_ASKED_QUESTION(targetPlayer.getName()));
		}
	}

	private boolean isInDuelZone(Player requester, Player target) {
		ZoneAttributes attribute = target.getRace() == requester.getRace() ? ZoneAttributes.DUEL_SAME_RACE_ENABLED : ZoneAttributes.DUEL_OTHER_RACE_ENABLED;
		if (!target.getWorldMapInstance().getTemplate().hasAttribute(attribute))
			return false;
		for (ZoneInstance zone : target.findZones()) {
			if (zone.getZoneTemplate().getZoneType() == ZoneClassName.DUEL && !zone.getZoneTemplate().hasZoneAttribute(attribute))
				return false;
		}
		return true;
	}

	/**
	 * Asks confirmation for the duel request
	 *
	 * @param requester
	 *          the player who requested the duel
	 * @param targetPlayer
	 *          the player who the requester wants to duel with
	 */
	public void confirmDuelWith(Player requester, Player targetPlayer) {
		// Check if requester isn't already in a duel and responder is same race
		if (requester.isEnemy(targetPlayer))
			return;

		RequestResponseHandler<Player> rrh = new RequestResponseHandler<>(targetPlayer) {

			@Override
			public void acceptRequest(Player targetPlayer, Player responder) {
				cancelDuelRequest(responder, targetPlayer);
			}
		};
		if (!requester.getResponseRequester().putRequest(SM_QUESTION_WINDOW.STR_DUEL_DO_YOU_WITHDRAW_REQUEST, rrh)) {
			if (targetPlayer.getResponseRequester().remove(SM_QUESTION_WINDOW.STR_DUEL_DO_YOU_ACCEPT_REQUEST))
				PacketSendUtility.sendPacket(targetPlayer, SM_CLOSE_QUESTION_WINDOW.CLOSE_QUESTION_WINDOW());
			PacketSendUtility.sendPacket(requester, SM_SYSTEM_MESSAGE.STR_DUEL_NOT_READY_TO_START_DUEL());
			return;
		}
		PacketSendUtility.sendPacket(requester,
			new SM_QUESTION_WINDOW(SM_QUESTION_WINDOW.STR_DUEL_DO_YOU_WITHDRAW_REQUEST, 0, 0, targetPlayer.getName()));
		PacketSendUtility.sendPacket(requester, SM_SYSTEM_MESSAGE.STR_DUEL_REQUEST_TO_PARTNER(targetPlayer.getName()));
	}

	/**
	 * Rejects the duel request
	 *
	 * @param requester
	 *          the duel requester
	 * @param responder
	 *          the duel responder
	 */
	private void rejectDuelRequest(Player requester, Player responder) {
		PacketSendUtility.sendPacket(requester, SM_CLOSE_QUESTION_WINDOW.STR_DUEL_HE_REJECT_DUEL(responder.getName()));
		PacketSendUtility.sendPacket(responder, SM_SYSTEM_MESSAGE.STR_DUEL_REJECT_DUEL(requester.getName()));
		requester.getResponseRequester().remove(SM_QUESTION_WINDOW.STR_DUEL_DO_YOU_WITHDRAW_REQUEST);
	}

	private void cancelDuelRequest(Player canceller, Player target) {
		PacketSendUtility.sendPacket(target, SM_CLOSE_QUESTION_WINDOW.STR_DUEL_REQUESTER_WITHDRAW_REQUEST(canceller.getName()));
		PacketSendUtility.sendPacket(canceller, SM_SYSTEM_MESSAGE.STR_DUEL_WITHDRAW_REQUEST(target.getName()));
		target.getResponseRequester().remove(SM_QUESTION_WINDOW.STR_DUEL_DO_YOU_ACCEPT_REQUEST);
	}

	/**
	 * Starts the duel
	 *
	 * @param requester
	 *          the player to start duel with
	 * @param responder
	 *          the other player
	 */
	private void startDuel(Player requester, Player responder) {
		closeWithdrawQuestion(requester);
		PacketSendUtility.sendPacket(requester, SM_DUEL.duelStarted(responder.getObjectId()));
		PacketSendUtility.sendPacket(responder, SM_DUEL.duelStarted(requester.getObjectId()));
		registerDuel(requester.getObjectId(), responder.getObjectId());
		CreatureMoveNotifier.notifyMove(requester);
		CreatureMoveNotifier.notifyMove(responder);
		scheduleDuelStart(requester, responder);
	}

	private void closeWithdrawQuestion(Player requester) {
		if (requester.getResponseRequester().remove(SM_QUESTION_WINDOW.STR_DUEL_DO_YOU_WITHDRAW_REQUEST))
			PacketSendUtility.sendPacket(requester, SM_CLOSE_QUESTION_WINDOW.CLOSE_QUESTION_WINDOW());
	}

	/**
	 * Lets the given player lose the duel, ending it
	 */
	public void loseDuel(Player loser) {
		Integer opponentId = getOpponentId(loser);
		if (opponentId == null) // not dueling
			return;
		onDuelEnd(DuelResult.DUEL_LOST, loser, opponentId); // Chain of Suffering must be ended before calling removeDuel
		Player winner = World.getInstance().getPlayer(opponentId);
		if (winner != null)
			onDuelEnd(DuelResult.DUEL_WON, winner, loser.getObjectId()); // Chain of Suffering must be ended before calling removeDuel
		removeDuel(loser);
	}

	private void endDebuffsByOpponent(Player player, int opponentId) {
		player.getEffectController().getAbnormalEffects().forEach(effect -> {
			if (effect.getTargetSlot() == SkillTargetSlot.DEBUFF && effect.getEffectorId() == opponentId)
				effect.endEffect();
		});
	}

	private void cancelSummonedObjectAttacks(Player target, int summonerId) {
		target.getKnownList().forEachNpc(npc -> {
			if (npc.getMaster().getObjectId() == summonerId) {
				Skill castingSkill = npc.getCastingSkill();
				if (castingSkill != null && target.equals(castingSkill.getFirstTarget()))
					npc.getController().cancelCurrentSkill(null);
			}
		});
	}

	private void scheduleDuelStart(Player requester, Player responder) {
		// the client shows a three second countdown before the fight, so the five minute limit starts afterwards
		Future<?> task = ThreadPoolManager.getInstance().schedule(() -> {
			if (isDueling(requester, responder))
				createDrawTask(requester, responder);
		}, DUEL_START_DELAY_SECONDS, TimeUnit.SECONDS);

		duelTasks.put(requester.getObjectId(), task);
		duelTasks.put(responder.getObjectId(), task);
	}

	private void createDrawTask(Player requester, Player responder) {
		// Schedule for draw
		Future<?> task = ThreadPoolManager.getInstance().schedule(() -> {
			if (isDueling(requester, responder)) {
				onDuelEnd(DuelResult.DUEL_DRAW, requester, responder.getObjectId());
				onDuelEnd(DuelResult.DUEL_DRAW, responder, requester.getObjectId());
				removeDuel(requester);
			}
		}, DUEL_DURATION_SECONDS, TimeUnit.SECONDS); // 5 minutes battle

		duelTasks.put(requester.getObjectId(), task);
		duelTasks.put(responder.getObjectId(), task);
	}

	private void onDuelEnd(DuelResult duelResult, Player player, int opponentId) {
		if (player.isTargeting(opponentId))
			player.getController().cancelCurrentSkill(null);
		endDebuffsByOpponent(player, opponentId);
		cancelSummonedObjectAttacks(player, opponentId);
		player.getAggroList().stream()
			.map(AggroInfo::getAttacker)
			.filter(attacker -> attacker.getMaster().getObjectId() == opponentId)
			.forEach(attacker -> player.getAggroList().remove(attacker, false));
		PacketSendUtility.sendPacket(player, SM_DUEL.duelResult(duelResult, PlayerService.getPlayerName(opponentId)));
	}

	public Integer getOpponentId(Player player) {
		return duels.get(player.getObjectId());
	}

	/**
	 * @return true if player is dueling
	 */
	public boolean isDueling(Player player) {
		Integer opponentId = getOpponentId(player);
		return opponentId != null && duels.get(opponentId) != null;
	}

	/**
	 * @return true if player is dueling given target
	 */
	public boolean isDueling(Player player, Player opponent) {
		Integer opponentId = getOpponentId(player);
		return opponentId != null && opponentId == opponent.getObjectId();
	}

	private void registerDuel(int requesterObjId, int responderObjId) {
		duels.put(requesterObjId, responderObjId);
		duels.put(responderObjId, requesterObjId);
	}

	private void removeDuel(Player player) {
		Integer opponentId = duels.remove(player.getObjectId());
		if (opponentId != null) {
			duels.remove(opponentId);
			removeAndEndTask(player.getObjectId());
			removeAndEndTask(opponentId);
			CreatureMoveNotifier.notifyMove(player);
			Player opponent = World.getInstance().getPlayer(opponentId);
			if (opponent != null)
				CreatureMoveNotifier.notifyMove(opponent);
		}
	}

	private void removeAndEndTask(int playerId) {
		Future<?> task = duelTasks.remove(playerId);
		if (task != null)
			task.cancel(false);
	}

	private static class SingletonHolder {

		protected static final DuelService instance = new DuelService();
	}
}
