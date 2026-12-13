package com.aionemu.gameserver.ai.manager;

import com.aionemu.gameserver.model.EmotionType;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.network.aion.serverpackets.SM_EMOTION;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.utils.PacketSendUtility;

/**
 * @author ATracer
 */
public class EmoteManager {

	/**
	 * Npc starts attacking from idle state
	 */
	public static final void emoteStartAttacking(Npc owner, Creature target) {
		owner.unsetState(CreatureState.WALK_MODE);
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
	public static final void emoteStopAttacking(Npc owner) {
		owner.unsetState(CreatureState.WEAPON_EQUIPPED);
		VisibleObject target = owner.getTarget();
		if (target instanceof Player) {
			PacketSendUtility.sendPacket((Player) target, SM_SYSTEM_MESSAGE.STR_UI_COMBAT_NPC_RETURN(owner.getObjectTemplate().getL10n()));
		}
	}

	/**
	 * Npc starts following other creature
	 */
	public static final void emoteStartFollowing(Npc owner) {
		owner.unsetState(CreatureState.WALK_MODE);
		PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, EmotionType.CHANGE_SPEED, 0, 0));
		PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, EmotionType.NEUTRALMODE_IN_MOVE, 0, 0));
	}

	/**
	 * Npc starts walking (either random or path). A sitting npc stands up first, so the clients show it standing while it walks.
	 */
	public static final void emoteStartWalking(Npc owner) {
		if (CreatureState.isSitting(owner.getState())) {
			owner.setState((owner.getState() & ~CreatureState.ANY_STANCE.getId()) | CreatureState.ACTIVE.getId());
			PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, EmotionType.STAND));
		}
		owner.setState(CreatureState.WALK_MODE);
		owner.getGameStats().updateSpeedIfChanged(); // walk speed, one packet only if it differs from the cached speed
		PacketSendUtility.broadcastPacket(owner, new SM_EMOTION(owner, EmotionType.WALK));
	}

	/**
	 * Npc stops walking
	 */
	public static final void emoteStopWalking(Npc owner) {
		owner.unsetState(CreatureState.WALK_MODE);
	}

	/**
	 * Npc starts returning to spawn location
	 */
	public static final void emoteStartReturning(Npc owner) {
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
