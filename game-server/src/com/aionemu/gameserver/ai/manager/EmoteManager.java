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
		if (owner.getWaypointMotion() != 0 || owner.hasWaypointRestMotion()) {
			owner.setWaypointMotion(0);
			owner.setWaypointRestMotion(false);
			PacketSendUtility.broadcastPacket(owner, new SM_SHOW_NPC_MOTION(owner.getObjectId(), MotionType.RESET, 0));
		}
		if (!owner.isInState(CreatureState.WEAPON_EQUIPPED)) {
			owner.setState(CreatureState.WEAPON_EQUIPPED);
			PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, EmotionType.CHANGE_SPEED, 0, target.getObjectId()));
			PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, EmotionType.ATTACKMODE_IN_MOVE, 0, target.getObjectId()));
		}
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
	 * Npc starts walking (either random or path)
	 */
	public static void emoteStartWalking(Npc owner) {
		boolean wasWeaponEquipped = owner.isInState(CreatureState.WEAPON_EQUIPPED);
		boolean stateChanged = wasWeaponEquipped || !owner.isInState(CreatureState.WALK_MODE);
		owner.unsetState(CreatureState.WEAPON_EQUIPPED);
		owner.setState(CreatureState.WALK_MODE);
		if (owner.getWaypointMotion() != 0 || owner.hasWaypointRestMotion()) {
			owner.setWaypointMotion(0);
			owner.setWaypointRestMotion(false);
			PacketSendUtility.broadcastPacket(owner, new SM_SHOW_NPC_MOTION(owner.getObjectId(), MotionType.RESET, 0));
		}
		if (stateChanged) {
			PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, EmotionType.CHANGE_SPEED));
			if (wasWeaponEquipped)
				PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, EmotionType.NEUTRALMODE_IN_MOVE));
		}
	}

	/**
	 * Npc starts running along a path (either normal run or combat run with weapon equipped)
	 */
	public static void emoteStartRunning(Npc owner, boolean weaponEquipped) {
		boolean wasWeaponEquipped = owner.isInState(CreatureState.WEAPON_EQUIPPED);
		int motion = weaponEquipped ? 13 : 7;
		boolean motionChanged = owner.getWaypointMotion() != motion;
		boolean stateChanged = owner.isInState(CreatureState.WALK_MODE) || wasWeaponEquipped != weaponEquipped;
		owner.unsetState(CreatureState.WALK_MODE);
		if (weaponEquipped)
			owner.setState(CreatureState.WEAPON_EQUIPPED);
		else
			owner.unsetState(CreatureState.WEAPON_EQUIPPED);
		if (motionChanged) {
			owner.setWaypointMotion(motion);
			owner.setWaypointRestMotion(false);
			PacketSendUtility.broadcastPacket(owner, new SM_SHOW_NPC_MOTION(owner.getObjectId(), MotionType.MOVE, motion));
		}
		if (stateChanged) {
			PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, EmotionType.CHANGE_SPEED));
			if (wasWeaponEquipped != weaponEquipped)
				PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, weaponEquipped ? EmotionType.ATTACKMODE_IN_MOVE : EmotionType.NEUTRALMODE_IN_MOVE));
		}
	}

	/**
	 * Applies a waypoint movement motion and updates weapon/walk stance accordingly.
	 * Motion 0 clears any active movement or rest motion with {@link MotionType#RESET} without changing stance.
	 */
	public static void applyWaypointMoveMotion(Npc owner, int motion) {
		if (motion == 0) {
			if (owner.getWaypointMotion() != 0 || owner.hasWaypointRestMotion()) {
				owner.setWaypointMotion(0);
				owner.setWaypointRestMotion(false);
				PacketSendUtility.broadcastPacket(owner, new SM_SHOW_NPC_MOTION(owner.getObjectId(), MotionType.RESET, 0));
			}
			return;
		}
		owner.setWaypointMotion(motion);
		owner.setWaypointRestMotion(false);
		PacketSendUtility.broadcastPacket(owner, new SM_SHOW_NPC_MOTION(owner.getObjectId(), MotionType.MOVE, motion));
		boolean wantWeapon = motion >= 13;
		boolean wantWalk = motion < 7;
		boolean wasWeapon = owner.isInState(CreatureState.WEAPON_EQUIPPED);
		boolean wasWalk = owner.isInState(CreatureState.WALK_MODE);
		if (wantWeapon)
			owner.setState(CreatureState.WEAPON_EQUIPPED);
		else
			owner.unsetState(CreatureState.WEAPON_EQUIPPED);
		if (wantWalk)
			owner.setState(CreatureState.WALK_MODE);
		else
			owner.unsetState(CreatureState.WALK_MODE);
		if (wasWeapon != wantWeapon || wasWalk != wantWalk) {
			PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, EmotionType.CHANGE_SPEED));
			if (wasWeapon != wantWeapon)
				PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, wantWeapon ? EmotionType.ATTACKMODE_IN_MOVE : EmotionType.NEUTRALMODE_IN_MOVE));
		}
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
		PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, EmotionType.CHANGE_SPEED, 0, 0));
		PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, EmotionType.NEUTRALMODE_IN_MOVE, 0, 0));
	}

	/**
	 * Npc starts idling
	 */
	public static void emoteStartIdling(Npc owner) {
		owner.setState(CreatureState.WALK_MODE);
		PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, EmotionType.CHANGE_SPEED, 0, 0));
		PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, EmotionType.NEUTRALMODE_IN_MOVE, 0, 0));
	}
}
