package com.aionemu.gameserver.network.aion.clientpackets;

import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.network.aion.AionConnection.State;

/**
 * @author alexa026, Avol, ATracer, KID
 */
public class CM_ATTACK extends AionClientPacket {

	private static final Logger log = LoggerFactory.getLogger(CM_ATTACK.class);
	/** Hard ceiling for the setups without an attack animation, which the corridor in AutoAttackValidator cannot bound */
	private static final int MAX_HIT_TIME_MILLIS = 10000;
	private int targetObjectId;
	/** Auto attack counter the client keeps per character, not per target, wrapping at 256. Unused, since we answer with our own counter. */
	@SuppressWarnings("unused")
	private int attackno;
	/** Milliseconds until the auto attack lands, from the animation marker of the equipped weapon plus the flight time of its projectile */
	private int time;
	/** Number of the attack animation the client played, 1 or 2, or 0 if unknown */
	private int animation;
	/** Set when the client's attack delay was changed in its memory */
	private boolean attackDelayModified;

	public CM_ATTACK(int opcode, Set<State> validStates) {
		super(opcode, validStates);
	}

	@Override
	protected void readImpl() {
		targetObjectId = readD();
		attackno = readUC();
		time = Math.min(readUH(), MAX_HIT_TIME_MILLIS);
		int type = readUC();
		animation = type & 0x7F;
		attackDelayModified = (type & 0x80) != 0;
	}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();
		if (player.isDead())
			return;

		if (player.isProtectionActive())
			player.getController().stopProtectionActiveTask();

		VisibleObject obj = player.getKnownList().getObject(targetObjectId);
		if (obj instanceof Creature) {
			player.getController().attackTarget((Creature) obj, time, animation, attackDelayModified);
		} else if (obj != null) {
			log.warn("{} attacking unsupported target {}", player, obj);
		}
	}
}
