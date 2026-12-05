package com.aionemu.gameserver.controllers.observer;

/**
 * @author ATracer
 */
public class StartMovingListener extends ActionObserver {

	private boolean effectorMoved = false;
	private long ignoreMovesUntilMillis;

	public StartMovingListener() {
		super(ObserverType.MOVE);
	}

	/**
	 * @return the effectorMoved
	 */
	public boolean isEffectorMoved() {
		return effectorMoved;
	}

	public void ignoreMovesUntil(long millis) {
		ignoreMovesUntilMillis = millis;
	}

	@Override
	public void moved() {
		if (System.currentTimeMillis() >= ignoreMovesUntilMillis)
			effectorMoved = true;
	}
}
