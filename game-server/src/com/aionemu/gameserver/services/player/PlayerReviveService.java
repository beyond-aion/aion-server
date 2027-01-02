package com.aionemu.gameserver.services.player;

import java.util.concurrent.FutureTask;

import org.slf4j.LoggerFactory;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.configs.administration.AdminConfig;
import com.aionemu.gameserver.controllers.PlayerController;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.EmotionType;
import com.aionemu.gameserver.model.Gender;
import com.aionemu.gameserver.model.TaskId;
import com.aionemu.gameserver.model.gameobjects.Item;
import com.aionemu.gameserver.model.gameobjects.Kisk;
import com.aionemu.gameserver.model.gameobjects.player.CustomPlayerState;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.player.ReviveType;
import com.aionemu.gameserver.model.team.alliance.PlayerAllianceService;
import com.aionemu.gameserver.model.team.common.legacy.GroupEvent;
import com.aionemu.gameserver.model.team.common.legacy.PlayerAllianceEvent;
import com.aionemu.gameserver.model.team.group.PlayerGroupService;
import com.aionemu.gameserver.model.templates.item.ItemUseLimits;
import com.aionemu.gameserver.model.templates.item.actions.ItemActions;
import com.aionemu.gameserver.model.templates.item.actions.SkillUseAction;
import com.aionemu.gameserver.network.aion.serverpackets.*;
import com.aionemu.gameserver.services.VortexService;
import com.aionemu.gameserver.services.panesterra.PanesterraService;
import com.aionemu.gameserver.services.teleport.TeleportService;
import com.aionemu.gameserver.services.vortex.DimensionalVortex;
import com.aionemu.gameserver.skillengine.effect.EffectTemplate;
import com.aionemu.gameserver.skillengine.effect.ResurrectEffect;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.skillengine.model.SkillTemplate;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.utils.audit.AuditLogger;
import com.aionemu.gameserver.world.World;
import com.aionemu.gameserver.world.WorldMap;
import com.aionemu.gameserver.world.WorldMapType;
import com.aionemu.gameserver.world.WorldPosition;

/**
 * @author Jego, xTz
 */
public class PlayerReviveService {

	private static final int RESURRECTION_TIMEOUT_MILLIS = 30 * 60 * 1000;
	private static final int KISK_WAIT_MILLIS = 10000;

	public static void duelRevive(Player player) {
		revive(player, 30, 30, false, 0);
		player.getGameStats().updateStatsAndSpeedVisually();
		player.unsetResPosState();
	}

	public static void skillRevive(Player player) {
		if (!player.getResStatus()) {
			AuditLogger.log(player, "possibly tried to use a selfres hack (accepted missing res by another player)");
			return;
		}
		revive(player, 35, 35, true, player.getResurrectionSkill());
		PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_REBIRTH_MASSAGE_ME());
		// if player was flying before res, start flying
		if (player.getIsFlyingBeforeDeath()) {
			player.getFlyController().startFly(true, true);
		} else {
			player.getGameStats().updateStatsAndSpeedVisually();
		}

		if (player.isInPrison())
			TeleportService.teleportToPrison(player);
		else if (player.isInResPostState())
			TeleportService.teleportTo(player, player.getWorldId(), player.getInstanceId(), player.getResPosX(), player.getResPosY(), player.getResPosZ());
		player.unsetResPosState();
		player.setIsFlyingBeforeDeath(false);
	}

	public static void rebirthRevive(Player player) {
		if (!player.canUseRebirthRevive()) {
			AuditLogger.log(player, "possibly tried to use a selfres hack (no rebirth effect present)");
			return;
		}

		boolean soulSickness = true;
		int rebirthResurrectPercent, rebirthSkillId;
		if (player.hasAccess(AdminConfig.AUTO_RES)) {
			rebirthSkillId = 0;
			rebirthResurrectPercent = 100;
			soulSickness = false;
		} else {
			rebirthSkillId = player.getRebirthEffect().getSkillId();
			rebirthResurrectPercent = player.getRebirthEffect().getResurrectPercent();
			if (rebirthResurrectPercent <= 0) {
				LoggerFactory.getLogger(PlayerReviveService.class).warn("Rebirth effect missing percent.");
				rebirthResurrectPercent = 5;
			}
		}

		revive(player, rebirthResurrectPercent, rebirthResurrectPercent, soulSickness, rebirthSkillId);
		PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_REBIRTH_MASSAGE_ME());
		// if player was flying before res, start flying
		if (player.getIsFlyingBeforeDeath()) {
			player.getFlyController().startFly(true, true);
		} else {
			player.getGameStats().updateStatsAndSpeedVisually();
		}

		if (player.isInPrison())
			TeleportService.teleportToPrison(player);
		player.unsetResPosState();
		player.setIsFlyingBeforeDeath(false);
	}

	public static void bindRevive(Player player) {
		bindRevive(player, 0);
	}

	public static void bindRevive(Player player, int skillId) {
		if (player.isInCustomState(CustomPlayerState.EVENT_MODE))
			revive(player, 100, 100, false, skillId);
		else
			revive(player, 25, 25, true, skillId);
		PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_REBIRTH_MASSAGE_ME());
		player.getGameStats().updateStatsAndSpeedVisually();
		if (player.isInPrison()) {
			TeleportService.teleportToPrison(player);
		} else if (player.isInCustomState(CustomPlayerState.EVENT_MODE)) {
			TeleportService.teleportToEvent(player);
		} else if (WorldMapType.getWorld(player.getWorldId()) == WorldMapType.BELUS) {
			PanesterraService.getInstance().reviveInEventLocation(player);
		} else if (!PanesterraService.getInstance().teleportToStartPosition(player)) {
			WorldPosition resPos = null;
			for (DimensionalVortex<?> vortex : VortexService.getInstance().getActiveInvasions().values()) {
				if (player.getRace() == vortex.getVortexLocation().getInvadersRace() && vortex.getVortexLocation().isInsideLocation(player)) {
					resPos = vortex.getVortexLocation().getResurrectionPoint();
					break;
				}
			}

			if (resPos != null)
				TeleportService.teleportTo(player, resPos);
			else
				TeleportService.moveToBindLocation(player);
		}
		player.unsetResPosState();
	}

	public static void kiskOrBindRevive(Player player) {
		kiskOrBindRevive(player, 0);
	}

	public static void kiskOrBindRevive(Player player, int skillId) {
		Kisk kisk = getAllowedKiskForRevive(player);
		if (kisk == null) {
			bindRevive(player, skillId);
			return;
		}
		kisk.resurrectionUsed();
		revive(player, 30, 30, false, skillId);
		PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_REBIRTH_MASSAGE_ME());
		player.getGameStats().updateStatsAndSpeedVisually();
		player.unsetResPosState();
		TeleportService.teleportTo(player, kisk.getPosition());
	}

	private static Kisk getAllowedKiskForRevive(Player player) {
		Kisk kisk = player.getKisk();
		if (kisk == null || !kisk.isActive() || !player.getWorldMapInstance().getInstanceHandler().allowKiskRevive())
			return null;
		if (player.isInPrison() || player.isInCustomState(CustomPlayerState.EVENT_MODE))
			return null;
		return kisk;
	}

	public static void instanceRevive(Player player) {
		instanceRevive(player, 0);
	}

	public static void instanceRevive(Player player, int skillId) {
		if (player.isInCustomState(CustomPlayerState.EVENT_MODE)) {
			revive(player, 100, 100, false, skillId);
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_REBIRTH_MASSAGE_ME());
			player.getGameStats().updateStatsAndSpeedVisually();
			TeleportService.teleportToEvent(player);
			return;
		}
		if (player.getPosition().getWorldMapInstance().getInstanceHandler().onReviveEvent(player))
			return;
		WorldMap map = World.getInstance().getWorldMap(player.getWorldId());
		WorldPosition startPos = player.getPosition().getWorldMapInstance().getStartPos();
		if (map == null || !map.isInstanceType() || startPos == null) {
			bindRevive(player, skillId);
			return;
		}
		revive(player, 25, 25, true, skillId);
		PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_REBIRTH_MASSAGE_ME());
		player.getGameStats().updateStatsAndSpeedVisually();
		PacketSendUtility.sendPacket(player, new SM_PLAYER_INFO(player));
		PacketSendUtility.sendPacket(player, SM_MOTION.playerMotions(player));
		TeleportService.teleportTo(player, startPos.getMapId(), startPos.getX(), startPos.getY(), startPos.getZ());
		player.unsetResPosState();
	}

	public static void revive(Player player, int hpPercent, int mpPercent, boolean setSoulSickness, int resurrectionSkill) {
		player.getController().cancelTask(TaskId.TELEPORT);
		player.getController().cancelTask(TaskId.RESURRECTION_TIMEOUT);
		player.unblockQuitting();
		player.getHotspot().clearBlock();
		player.getKnownList().forEachPlayer(p -> {
			if (player.equals(p.getTarget()))
				p.setTarget(null);
		});
		boolean isNoResurrectPenalty = player.getEffectController().hasAbnormalEffect(Effect::isNoResurrectPenalty);
		player.setPlayerResActivate(false);
		player.getLifeStats().setCurrentHpPercent(isNoResurrectPenalty ? 100 : hpPercent);
		player.getLifeStats().setCurrentMpPercent(isNoResurrectPenalty ? 100 : mpPercent);
		if (player.getCommonData().getDp() > 0 && !isNoResurrectPenalty)
			player.getCommonData().setDp(0);
		if (!isNoResurrectPenalty && setSoulSickness) {
			player.getController().updateSoulSickness(resurrectionSkill);
		}
		player.setResurrectionSkill(0);
		player.getAggroList().clear();
		player.getController().onBeforeSpawn();
		if (player.isInGroup()) {
			PlayerGroupService.updateGroup(player, GroupEvent.MOVEMENT);
		}
		if (player.isInAlliance()) {
			PlayerAllianceService.updateAlliance(player, PlayerAllianceEvent.MOVEMENT);
		}
		PacketSendUtility.broadcastPacket(player, new SM_EMOTION(player, EmotionType.RESURRECT), true);
	}

	public static void itemSelfRevive(Player player) {
		Item item = player.getSelfRezStone();
		if (item == null) {
			AuditLogger.log(player, "tried to use selfres without having the required selfres stone");
			return;
		}

		// Add Cooldown and use item
		ItemUseLimits useLimits = item.getItemTemplate().getUseLimits();
		int useDelay = useLimits.getDelayTime();
		player.addItemCoolDown(useLimits.getDelayId(), System.currentTimeMillis() + useDelay, useDelay / 1000);
		player.getController().cancelUseItem();
		PacketSendUtility.broadcastPacket(player,
			new SM_ITEM_USAGE_ANIMATION(player.getObjectId(), item.getObjectId(), item.getItemTemplate().getTemplateId()), true);
		if (!player.getInventory().decreaseByObjectId(item.getObjectId(), 1)) {
			AuditLogger.log(player, "tried to use selfres without having the required selfres stone");
			return;
		}
		// Tombstone Self-Rez retail verified 15%
		revive(player, 15, 15, true, getSoulSicknessSkillId(item));
		PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_REBIRTH_MASSAGE_ME());
		// if player was flying before res, start flying
		if (player.getIsFlyingBeforeDeath()) {
			player.getFlyController().startFly(true, true);
		} else {
			player.getGameStats().updateStatsAndSpeedVisually();
		}

		if (player.isInPrison())
			TeleportService.teleportToPrison(player);
		player.unsetResPosState();
		player.setIsFlyingBeforeDeath(false);

	}

	private static int getSoulSicknessSkillId(Item resurrectionStone) {
		ItemActions actions = resurrectionStone.getItemTemplate().getActions();
		SkillUseAction skillUseAction = actions == null ? null : actions.getSkillUseAction();
		if (skillUseAction == null)
			return 0;
		SkillTemplate skillTemplate = DataManager.SKILL_DATA.getSkillTemplate(skillUseAction.getSkillId());
		if (skillTemplate == null || skillTemplate.getEffects() == null)
			return 0;
		for (EffectTemplate effect : skillTemplate.getEffects().getEffects()) {
			if (effect instanceof ResurrectEffect resurrectEffect)
				return resurrectEffect.getSkillId();
		}
		return 0;
	}

	/**
	 * @return True if the player has no Abyss Points in Reshanta. Any revive then takes the player to the bind point, also one the player chose
	 *         in the death window or accepted from someone else.
	 */
	public static boolean isLimitedToBindRevive(Player player) {
		return player.getWorldId() == WorldMapType.RESHANTA.getId() && player.getAbyssRank().getAp() <= 0;
	}

	/**
	 * Revives the player as chosen in the death window. The client shows the window when the death animation ends and allows a kisk or a resurrection
	 * point only after a countdown that starts then. Retail doesn't check this, so a client showing the window early or a forged packet revived at
	 * once, e.g. by a self-resurrection stone in the middle of the animation, and a self-resurrection after the client dropped it. Here an early choice
	 * waits until the client would have allowed it, and a dropped one is ignored.
	 */
	public static void reviveAsChosen(Player player, ReviveType reviveType) {
		if (player.getController().hasTask(TaskId.TELEPORT))
			return;
		ReviveType type = isLimitedToBindRevive(player) ? ReviveType.BIND_REVIVE : reviveType;
		if ((type == ReviveType.REBIRTH_REVIVE || type == ReviveType.ITEM_SELF_REVIVE) && player.getController().isSelfReviveExpired())
			return;
		long delayMillis = type == ReviveType.SKILL_REVIVE ? 0 : player.getController().getMillisUntilDeathWindow() + getCountdownMillis(player, type);
		if (delayMillis <= 0)
			reviveBy(player, type);
		else
			scheduleRevive(player, (int) delayMillis, () -> reviveBy(player, type), false);
	}

	/**
	 * @return The length of the death animation, at whose end the client opens the death window. Every death animation of a character plays the same
	 *         animation file, one for the ground and one for the air per gender, whatever the weapon and stance. A robot rider leaves the robot on
	 *         death and dies like anyone else.
	 */
	public static int getDeathWindowDelayMillis(Player player) {
		boolean female = player.getGender() == Gender.FEMALE;
		if (player.isFlying())
			return female ? 2433 : 1833;
		return female ? 6367 : 4000;
	}

	private static int getCountdownMillis(Player player, ReviveType type) {
		return switch (type) {
			case KISK_REVIVE -> KISK_WAIT_MILLIS;
			case INSTANCE_REVIVE, OBELISK_REVIVE -> player.getWorldMapInstance().getInstanceHandler().getResurrectionPointWaitMillis();
			default -> 0;
		};
	}

	private static void reviveBy(Player player, ReviveType type) {
		switch (type) {
			case BIND_REVIVE, OBELISK_REVIVE -> bindRevive(player);
			case REBIRTH_REVIVE -> rebirthRevive(player);
			case ITEM_SELF_REVIVE -> itemSelfRevive(player);
			case SKILL_REVIVE -> skillRevive(player);
			case KISK_REVIVE -> kiskOrBindRevive(player);
			case INSTANCE_REVIVE -> instanceRevive(player);
		}
	}

	/**
	 * Schedules the automatic revive after a lethal fall or a death by an Abyss defense, unless another revive is already scheduled. It follows
	 * within a second, like on the next tick of a per second timer.
	 */
	public static void scheduleForcedDeathRevive(Player player) {
		if (player.isDead())
			scheduleRevive(player, Rnd.get(1, 1000), () -> reviveAtBase(player, 0, true), false);
	}

	/**
	 * Schedules the revive of a player who died under a resurrect base effect, like the one of Chain of Suffering: on the fifth tick of a per second
	 * timer, without the resurrection options, at the instance's resurrection point or else at the bind point.
	 */
	public static void scheduleResurrectBaseRevive(Player player, int skillId) {
		scheduleRevive(player, Rnd.get(4001, 5000), () -> reviveAtBase(player, skillId, false), true);
	}

	/**
	 * Schedules the revive of a player who stays dead with the resurrection options for 30 minutes, at the instance's resurrection point or else at
	 * the bind point. The timeout of a later death replaces it.
	 */
	public static void scheduleResurrectionTimeout(Player player) {
		PlayerController controller = player.getController();
		controller.addTask(TaskId.RESURRECTION_TIMEOUT, ThreadPoolManager.getInstance().schedule(() -> {
			if (player.isDead() && !controller.hasScheduledTask(TaskId.TELEPORT))
				reviveAtBase(player, 0, false);
		}, RESURRECTION_TIMEOUT_MILLIS));
	}

	private static void scheduleRevive(Player player, int delayMillis, Runnable revive, boolean replacePendingTeleport) {
		PlayerController controller = player.getController();
		// registered before scheduling as the delay can be a single millisecond, like the pending teleports of TeleportService
		FutureTask<Void> reviveTask = new FutureTask<>(() -> {
			if (player.isDead())
				revive.run();
		}, null);
		if (replacePendingTeleport)
			controller.addTask(TaskId.TELEPORT, reviveTask);
		else if (!controller.addTaskIfNotScheduled(TaskId.TELEPORT, reviveTask))
			return;
		ThreadPoolManager.getInstance().schedule(() -> {
			// removed before running, since the revive's teleport must not see it
			if (controller.removeTask(TaskId.TELEPORT, reviveTask))
				reviveTask.run();
		}, delayMillis);
	}

	/**
	 * Revives the player at the place the death window would offer first: the instance's resurrection point, else an active kisk if allowed, else the
	 * bind point. See {@link #isLimitedToBindRevive} for an exception.
	 */
	private static void reviveAtBase(Player player, int skillId, boolean allowKisk) {
		if (player.getWorldMapInstance().getInstanceHandler().allowInstanceRevive())
			instanceRevive(player, skillId);
		else if (allowKisk && !isLimitedToBindRevive(player))
			kiskOrBindRevive(player, skillId);
		else
			bindRevive(player, skillId);
	}
}
