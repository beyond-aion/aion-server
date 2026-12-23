package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.AionServerPacket;

/**
 * Controls waypoint-driven animations for an NPC (resetting active motion, playing a one-shot waypoint action, playing a timed rest animation, or
 * overriding the movement animation along a route).
 */
public class SM_SHOW_NPC_MOTION extends AionServerPacket {

	public enum MotionType {
		/** Clears any active waypoint motion (e.g. when entering combat). */
		RESET(0),
		/** Plays a one-shot animation upon arriving at or leaving a waypoint. */
		WAYPOINT(1),
		/** Plays a rest animation while paused at a waypoint ({@code motionParam} holds the rest duration in ms). */
		REST(2),
		/**
		 * Sets a persistent movement animation override along a route ({@code 1..6} walk, {@code 7..12} normal run, {@code 13+} combat run, {@code 0}
		 * clears it). Replayed to players when the NPC enters their visibility range.
		 */
		MOVE(3);

		private final int id;

		MotionType(int id) {
			this.id = id;
		}

		public int getId() {
			return id;
		}
	}

	private final int npcObjectId;
	private final MotionType motionType;
	private final int motion;
	private final int motionParam;

	public SM_SHOW_NPC_MOTION(int npcObjectId, MotionType motionType, int motion) {
		this(npcObjectId, motionType, motion, 0);
	}

	public SM_SHOW_NPC_MOTION(int npcObjectId, MotionType motionType, int motion, int motionParam) {
		this.npcObjectId = npcObjectId;
		this.motionType = motionType;
		this.motion = motion;
		this.motionParam = motionParam;
	}

	@Override
	protected void writeImpl(AionConnection con) {
		writeD(npcObjectId);
		writeC(motionType.getId());
		writeD(motion);
		writeD(motionParam);
	}
}
