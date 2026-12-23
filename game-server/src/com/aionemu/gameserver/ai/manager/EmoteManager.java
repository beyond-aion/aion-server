package com.aionemu.gameserver.ai.manager;

import com.aionemu.gameserver.model.EmotionType;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.network.aion.serverpackets.SM_EMOTION;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SHOW_NPC_MOTION;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SHOW_NPC_MOTION.MotionType;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.utils.PacketSendUtility;

/**
 * @author ATracer
 */
public class EmoteManager {

	/**
	 * Npc starts attacking from idle state
	 */
	public static void emoteStartAttacking(Npc owner, Creature target) {
		owner.unsetState(CreatureState.WALK_MODE);
		if (owner.getWaypointMotion() != 0) {
			owner.setWaypointMotion(0);
			PacketSendUtility.broadcastPacket(owner, new SM_SHOW_NPC_MOTION(owner.getObjectId(), MotionType.RESET, 0));
		}
		boolean weaponWasEquipped = owner.isInState(CreatureState.WEAPON_EQUIPPED);
		if (!weaponWasEquipped)
			owner.setState(CreatureState.WEAPON_EQUIPPED);
		owner.getGameStats().updateSpeedIfChanged(); // fight speed, also when combat interrupted a return; one packet only if the speed changed
		if (!weaponWasEquipped)
			PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, EmotionType.ATTACKMODE_IN_MOVE, 0, target.getObjectId()));
	}

	/**
	 * Npc stops attacking
	 */
	public static void emoteStopAttacking(Npc owner) {
		owner.unsetState(CreatureState.WEAPON_EQUIPPED);
		VisibleObject target = owner.getTarget();
		if (target instanceof Player) {
			PacketSendUtility.sendPacket((Player) target, SM_SYSTEM_MESSAGE.STR_UI_COMBAT_NPC_RETURN(owner.getObjectTemplate().getL10n()));
		}
	}

	/**
	 * Npc starts following other creature
	 */
	public static void emoteStartFollowing(Npc owner) {
		owner.unsetState(CreatureState.WALK_MODE);
		PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, EmotionType.CHANGE_SPEED, 0, 0));
		PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, EmotionType.NEUTRALMODE_IN_MOVE, 0, 0));
	}

	/**
	 * Npc starts walking (either random or path). A sitting npc stands up first, so the clients show it standing while it walks.
	 */
	public static void emoteStartWalking(Npc owner) {
		if (CreatureState.isSitting(owner.getState())) {
			owner.setState((owner.getState() & ~CreatureState.ANY_STANCE.getId()) | CreatureState.ACTIVE.getId());
			PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, EmotionType.STAND));
		}
		boolean wasWeaponEquipped = owner.isInState(CreatureState.WEAPON_EQUIPPED);
		owner.unsetState(CreatureState.WEAPON_EQUIPPED);
		owner.setState(CreatureState.WALK_MODE);
		if (owner.getWaypointMotion() != 0) {
			owner.setWaypointMotion(0);
			PacketSendUtility.broadcastPacket(owner, new SM_SHOW_NPC_MOTION(owner.getObjectId(), MotionType.MOVE, 0));
		}
		owner.getGameStats().updateSpeedIfChanged(); // walk speed, one packet only if it differs from the cached speed
		if (wasWeaponEquipped)
			PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, EmotionType.NEUTRALMODE_IN_MOVE));
	}

	/**
	 * Npc starts running along a path (either normal run or combat run with weapon equipped)
	 */
	public static void emoteStartRunning(Npc owner, boolean weaponEquipped) {
		if (CreatureState.isSitting(owner.getState())) {
			owner.setState((owner.getState() & ~CreatureState.ANY_STANCE.getId()) | CreatureState.ACTIVE.getId());
			PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, EmotionType.STAND));
		}
		boolean wasWeaponEquipped = owner.isInState(CreatureState.WEAPON_EQUIPPED);
		int motion = weaponEquipped ? 13 : 7;
		boolean motionChanged = owner.getWaypointMotion() != motion;
		owner.unsetState(CreatureState.WALK_MODE);
		if (weaponEquipped)
			owner.setState(CreatureState.WEAPON_EQUIPPED);
		else
			owner.unsetState(CreatureState.WEAPON_EQUIPPED);
		if (motionChanged) {
			owner.setWaypointMotion(motion);
			PacketSendUtility.broadcastPacket(owner, new SM_SHOW_NPC_MOTION(owner.getObjectId(), MotionType.MOVE, motion));
		}
		owner.getGameStats().updateSpeedIfChanged();
		if (wasWeaponEquipped != weaponEquipped)
			PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, weaponEquipped ? EmotionType.ATTACKMODE_IN_MOVE : EmotionType.NEUTRALMODE_IN_MOVE));
	}

	/**
	 * Npc stops walking
	 */
	public static void emoteStopWalking(Npc owner) {
		owner.unsetState(CreatureState.WALK_MODE);
	}

	/**
	 * Npc starts returning to spawn location
	 */
	public static void emoteStartReturning(Npc owner) {
		// the return runs at run speed, not in walk mode; emoteStopAttacking has cleared WEAPON_EQUIPPED, so the stats cache sends run speed once (fight speed -> run speed)
		owner.unsetState(CreatureState.WALK_MODE);
		owner.getGameStats().updateSpeedIfChanged();
		PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, EmotionType.NEUTRALMODE_IN_MOVE, 0, 0));
	}

	/**
	 * @param owner
	 * @param putWeaponAway true after a fight, where the walk home sends the put-away emote; false for a NPC that never drew its weapon, which sends none
	 */
	public static final void emoteStartWalkingHome(Npc owner, boolean putWeaponAway) {
		owner.setState(CreatureState.WALK_MODE);
		owner.getGameStats().updateSpeedIfChanged(); // walk speed, one packet only if it changed
		if (putWeaponAway)
			PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, EmotionType.NEUTRALMODE_IN_MOVE, 0, 0));
	}

	/**
	 * Npc starts idling
	 */
	public static void emoteStartIdling(Npc owner) {
		owner.setState(CreatureState.WALK_MODE); // the speed packet follows from the caller (ReturningEventHandler.onBackHome) once the state is final
		PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, EmotionType.NEUTRALMODE_IN_MOVE, 0, 0));
	}
}
