package com.aionemu.gameserver.skillengine.effect;

import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.utils.PositionUtil;

final class FearTask extends ForcedMovementTask {

	/** Maximum heading deviation from the direct escape route, in heading units (3° each), one entry per attempt. */
	private static final byte[] PLAYER_HEADING_DEVIATIONS = { 6, 6, 6, 6 };
	/** Npcs try harder to get away, so their deviation cone widens with each attempt. */
	private static final byte[] NPC_HEADING_DEVIATIONS = { 6, 17, 28, 38, 49 };
	/** No step is taken while the target is farther away from the source of its fear than this. */
	private static final int LEASH_DISTANCE = 100;
	/** Closer than this the direction away from the source is undefined, and the target runs where the source faces. */
	private static final float MIN_ESCAPE_DISTANCE = 0.05f;

	private final Creature effector;

	FearTask(Creature effector, Creature effected) {
		super(effected);
		this.effector = effector;
	}

	@Override
	protected boolean isInControl() {
		return effected.getEffectController().isUnderFear();
	}

	@Override
	protected boolean act() {
		if (!PositionUtil.isInRangeLimited(effected, effector, 0, LEASH_DISTANCE))
			return false;
		return step(getEscapeHeading(), effected instanceof Npc ? NPC_HEADING_DEVIATIONS : PLAYER_HEADING_DEVIATIONS);
	}

	private byte getEscapeHeading() {
		if (Math.abs(effected.getX() - effector.getX()) < MIN_ESCAPE_DISTANCE && Math.abs(effected.getY() - effector.getY()) < MIN_ESCAPE_DISTANCE)
			return effector.getHeading();
		return PositionUtil.convertAngleToHeading(PositionUtil.calculateAngleFrom(effector, effected));
	}
}
