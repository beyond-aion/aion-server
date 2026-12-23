package com.aionemu.gameserver.network.aion.clientpackets;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.model.EmotionType;
import com.aionemu.gameserver.model.actions.PlayerMode;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.model.templates.flypath.FlightPath;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_EMOTION;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.skillengine.effect.AbnormalState;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.audit.AuditLogger;

/**
 * @author SoulKeeper, nerolory
 */
public class CM_EMOTION extends AionClientPacket {

	/**
	 * Logger
	 */
	private static final Logger log = LoggerFactory.getLogger(CM_EMOTION.class);
	private static final float MAX_CHAIR_DISTANCE = 10;
	/**
	 * Emotion number
	 */
	private EmotionType emotionType;
	/**
	 * Emotion number
	 */
	private int emotion;
	/**
	 * Coordinates of player
	 */
	private float x, y, z;
	private byte heading;

	private int targetObjectId;

	/**
	 * Read data
	 */
	@Override
	protected void readImpl() {
		int et = readUC();
		emotionType = EmotionType.getEmotionTypeById(et);

		switch (emotionType) {
			case SELECT_TARGET:// select target
			case JUMP: // jump
			case SIT: // resting
			case STAND: // end resting
			case LAND_FLYTELEPORT: // fly teleport land
			case FLY: // fly up
			case LAND: // land
			case DIE: // die
			case EMOTE_END: // duel end
			case WALK: // walk on
			case RUN: // walk off
			case OPEN_DOOR: // open static doors
			case CLOSE_DOOR: // close static doors
			case POWERSHARD_ON: // powershard on
			case POWERSHARD_OFF: // powershard off
			case ATTACKMODE_IN_MOVE: // get equip weapon
			case ATTACKMODE_IN_STANDING: // get equip weapon
			case NEUTRALMODE_IN_MOVE: // remove equip weapon
			case NEUTRALMODE_IN_STANDING: // remove equip weapon
			case END_SPRINT:
				break;
			case WINDSTREAM_STRAFE:
				readC(); // unk 2
				break;
			case START_SPRINT:
				readD(); // unk 1
				break;
			case EMOTE:
				emotion = readUH();
				targetObjectId = readD();
				break;
			case CHAIR_SIT: // sit on chair
			case CHAIR_UP: // stand on chair
				x = readF();
				y = readF();
				z = readF();
				heading = readC();
				break;
			default:
				log.error("Unknown emotion type? 0x{}", Integer.toHexString(et).toUpperCase());
				break;
		}
	}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();
		if (player.isDead()) {
			return;
		}

		if (player.isUsingFlightPath(FlightPath.Type.WINDSTREAM)) {
			if (emotionType == EmotionType.LAND || emotionType == EmotionType.LAND_FLYTELEPORT && !player.getFlyController().canLandFromWindstream())
				return;
		}

		if (emotionType != EmotionType.SELECT_TARGET && emotionType != EmotionType.ATTACKMODE_IN_MOVE
			&& emotionType != EmotionType.ATTACKMODE_IN_STANDING && emotionType != EmotionType.NEUTRALMODE_IN_MOVE
			&& emotionType != EmotionType.NEUTRALMODE_IN_STANDING) {
			if (player.getEffectController().isInAnyAbnormalState(AbnormalState.CANT_MOVE_STATE) || player.getEffectController().isUnderFear() || player.getEffectController().isConfused()) {
				return;
			}
		}

		if (player.isInState(CreatureState.PRIVATE_SHOP) || player.isInAttackMode()
			&& (emotionType == EmotionType.CHAIR_SIT || emotionType == EmotionType.JUMP))
			return;
		if ((emotionType == EmotionType.CHAIR_SIT || emotionType == EmotionType.CHAIR_UP) && !PositionUtil.isInRange(player, x, y, z, MAX_CHAIR_DISTANCE)) {
			AuditLogger.log(player, "tried to " + emotionType + " at " + x + ", " + y + ", " + z + " from " + player.getPosition());
			return;
		}

		if (emotionType == EmotionType.SELECT_TARGET) // the target change itself comes with CM_TARGET_SELECT
			return;

		// check for stance
		if (player.getController().isUnderStance()) {
			switch (emotionType) {
				case FLY:
					PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_SKILL_CAN_NOT_TAKE_OFF__WHILE_IN_CURRENT_STANCE());
					return;
				default:
					PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_SKILL_CAN_NOT_CHANGE_MODE__WHILE_IN_CURRENT_STANCE());
					return;
			}
		}

		if (cancelsActions(emotionType))
			player.getController().cancelAllActions();

		switch (emotionType) {
			case SIT:
				if (player.isInState(CreatureState.PRIVATE_SHOP)) {
					return;
				}
				player.getObserveController().notifySitObservers();
				if (player.isInPlayerMode(PlayerMode.RIDE)) {
					player.unsetPlayerMode(PlayerMode.RIDE);
				}
				player.setState(CreatureState.RESTING);
				break;
			case STAND:
				player.unsetState(CreatureState.RESTING);
				break;
			case CHAIR_SIT:
				player.setState(CreatureState.CHAIR, true);
				break;
			case CHAIR_UP:
				if (player.isInState(CreatureState.CHAIR))
					player.setState(CreatureState.ACTIVE, true);
				break;
			case LAND_FLYTELEPORT:
				player.getController().onFlyTeleportEnd();
				break;
			case FLY:
				if (!player.getFlyController().startFly(false, false))
					return;
				player.getController().cancelAllActions();
				break;
			case LAND:
				player.getController().cancelAllActions();
				player.getFlyController().endFly(false);
				break;
			case ATTACKMODE_IN_MOVE:
			case ATTACKMODE_IN_STANDING:
				player.setState(CreatureState.WEAPON_EQUIPPED);
				break;
			case NEUTRALMODE_IN_MOVE:
			case NEUTRALMODE_IN_STANDING:
				player.unsetState(CreatureState.WEAPON_EQUIPPED);
				break;
			case WALK:
				if (player.isFlying()) // cannot toggle walk when flying or gliding
					return;
				player.getController().cancelAllActions();
				player.setState(CreatureState.WALK_MODE);
				break;
			case RUN:
				player.unsetState(CreatureState.WALK_MODE);
				break;
			case OPEN_DOOR:
			case CLOSE_DOOR:
				break;
			case POWERSHARD_ON:
				if (!player.getEquipment().isPowerShardEquipped()) {
					PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_WEAPON_BOOST_NO_BOOSTER_EQUIPED());
					return;
				}
				player.getController().cancelAllActions();
				PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_WEAPON_BOOST_BOOST_MODE_STARTED());
				player.setState(CreatureState.POWERSHARD);
				break;
			case POWERSHARD_OFF:
				PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_WEAPON_BOOST_BOOST_MODE_ENDED());
				player.unsetState(CreatureState.POWERSHARD);
				break;
			case START_SPRINT:
				if (!player.isInPlayerMode(PlayerMode.RIDE) || player.getLifeStats().getCurrentFp() < player.ride.getStartFp() || player.isFlying()
					|| !player.ride.canSprint()) {
					return;
				}
				player.getController().cancelAllActions();
				player.setSprintMode(true);
				player.getLifeStats().triggerFpReduce();
				break;
			case END_SPRINT:
				if (!player.isInPlayerMode(PlayerMode.RIDE) || !player.ride.canSprint() || !player.isInSprintMode()) {
					return;
				}
				player.getController().cancelAllActions();
				player.setSprintMode(false);
				player.getLifeStats().triggerFpRestore();
				break;
		}

		if (player.getEmotions().canUse(emotion)) {
			PacketSendUtility.broadcastToSightedPlayers(player, new SM_EMOTION(player, emotionType, emotion, x, y, z, heading, getTargetObjectId(player)), true);
		}

		if (player.isProtectionActive())
			player.getController().stopProtectionActiveTask();
	}

	/**
	 * @return True if the action ends casts, item uses, gathering, crafting, and bind point teleport casts. Emotes and standing up from a chair don't.
	 *         FLY, LAND, WALK, POWERSHARD_ON, START_SPRINT, and END_SPRINT end them in their own case, once the action is allowed.
	 */
	private static boolean cancelsActions(EmotionType type) {
		return switch (type) {
			case JUMP, SIT, STAND, CHAIR_SIT, LAND_FLYTELEPORT, ATTACKMODE_IN_MOVE, NEUTRALMODE_IN_MOVE, RUN, POWERSHARD_OFF, ATTACKMODE_IN_STANDING,
				NEUTRALMODE_IN_STANDING -> true;
			default -> false;
		};
	}

	private int getTargetObjectId(Player player) {
		return player.getTarget() == null ? targetObjectId : player.getTarget().getObjectId();
	}
}
