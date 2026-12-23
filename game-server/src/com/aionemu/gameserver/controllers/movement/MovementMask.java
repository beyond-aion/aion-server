package com.aionemu.gameserver.controllers.movement;

/**
 * @author Mr. Poke, Neon
 */
public class MovementMask {

	/**
	 * When stopping or instant action (this is zero, so a movement with any other flag has no immediate in it)
	 */
	public static final byte IMMEDIATE = (byte) 0x00;

	/**
	 * When the creature is thrown in an arc, e.g. by a jump trigger. Clients replay a move with this flag as a ballistic curve.
	 */
	public static final byte ARC = (byte) 0x02; // 2

	/**
	 * When gliding
	 */
	public static final byte GLIDE = (byte) 0x04; // 4

	/**
	 * When falling
	 */
	public static final byte FALL = (byte) 0x08; // 8

	/**
	 * When standing on moving objects like elevators
	 */
	public static final byte VEHICLE = (byte) 0x10; // 16

	/**
	 * Absolute destination coordinates (e.g. mouse related movement). Movements without this flag use relative directions.
	 */
	public static final byte ABSOLUTE = (byte) 0x20; // 32

	/**
	 * When changing direction or move state
	 * Tells the client that data is present (vector or absolute)
	 */
	public static final byte HAS_DATA = (byte) 0x40; // 64

	/**
	 * When coords change, but not if heading updates
	 * Sets 'move' state in client
	 */
	public static final byte MOVE = (byte) 0x80; // 128

	/**
	 * Movement type reported while following a flight path. The client keeps sending normal move packets along the path, but its
	 * state packet names the path flight as a position update with the arc flag instead.
	 */
	public static final byte PATH_FLY = (byte) (MOVE | ARC); // 130

	/**
	 * A position with a movement vector which clients integrate as a ballistic curve, the one combination that makes them animate a drop rather than
	 * walk the creature to a point.
	 */
	public static final byte ARC_MOVE = (byte) (MOVE | HAS_DATA | ARC); // 194

	/** The NPC turns on the spot first, then moves (adds 300 ms). */
	public static final byte NPC_TURN = (byte) 0x02; // 2
	/** The NPC turns while moving, walking an arc (random walk). */
	public static final byte NPC_ROTATE = (byte) 0x04; // 4
	/** The client does not stop at the goal but keeps walking slowly until the next packet (route walk). */
	public static final byte NPC_CONTINUE = (byte) 0x08; // 8
	public static final byte NPC_MOVE_TO_GOAL = (byte) (MOVE | HAS_DATA | ABSOLUTE); // 0xE0
	public static final byte NPC_TURN_MOVE_TO_GOAL = (byte) (NPC_MOVE_TO_GOAL | NPC_TURN); // 0xE2
	public static final byte NPC_ROTATE_MOVE_TO_GOAL = (byte) (NPC_MOVE_TO_GOAL | NPC_ROTATE); // 0xE4
	public static final byte NPC_MOVE_TO_GOAL_AND_CONTINUE = (byte) (NPC_MOVE_TO_GOAL | NPC_CONTINUE); // 0xE8
	public static final byte NPC_TURN_MOVE_TO_GOAL_AND_CONTINUE = (byte) (NPC_MOVE_TO_GOAL_AND_CONTINUE | NPC_TURN); // 0xEA
}
