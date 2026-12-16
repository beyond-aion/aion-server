package com.aionemu.gameserver.ai.manager;

/**
 * The timing of a chase-time give-up: the give-up is never made in the middle of a running movement step, attack animation or skill
 * cast. It waits for the end of the animation first, then for the end of the step, and it runs at the first moment when neither runs anymore.
 */
public final class GiveUpTiming {

	private GiveUpTiming() {
	}

	/**
	 * The action of one check of the chase time.
	 *
	 * @param expired          the chase time has run out
	 * @param animationRunning an attack or skill animation, or a cast, still runs
	 * @param stepRunning      a movement step still runs
	 * @return {@link GiveUpAction#NOTHING} if the chase time has not run out; otherwise the wait for a running animation first, then for a running step, else
	 * {@link GiveUpAction#GIVE_UP_NOW}
	 */
	public static GiveUpAction decide(boolean expired, boolean animationRunning, boolean stepRunning) {
		if (!expired)
			return GiveUpAction.NOTHING;
		if (animationRunning)
			return GiveUpAction.WAIT_FOR_ANIMATION;
		if (stepRunning)
			return GiveUpAction.WAIT_FOR_STEP;
		return GiveUpAction.GIVE_UP_NOW;
	}
}
