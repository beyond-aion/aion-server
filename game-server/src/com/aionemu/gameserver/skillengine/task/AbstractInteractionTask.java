package com.aionemu.gameserver.skillengine.task;

import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.services.RecallService;
import com.aionemu.gameserver.services.RecallService.CancelReason;
import com.aionemu.gameserver.utils.ThreadPoolManager;

/**
 * @author ATracer
 */
public abstract class AbstractInteractionTask {

	private final AtomicBoolean ended = new AtomicBoolean();
	private volatile Future<?> task;
	protected int interval;
	protected int delay;

	protected final Player requester;
	protected final VisibleObject responder;

	public AbstractInteractionTask(Player requester, VisibleObject responder) {
		this.requester = requester;
		if (responder == null)
			this.responder = requester;
		else
			this.responder = responder;
	}

	/**
	 * Called on each interaction
	 */
	protected abstract boolean onInteraction();

	/**
	 * Called when interaction is complete
	 */
	protected abstract void onInteractionFinish();

	/**
	 * Called before interaction is started
	 */
	protected abstract void onInteractionStart();

	/**
	 * Called when interaction is not complete and need to be aborted
	 */
	protected abstract void onInteractionAbort();

	/**
	 * Interaction scheduling method
	 */
	public void start() {
		AbstractInteractionTask oldTask = requester.getInteractionTask();
		if (oldTask != null)
			oldTask.abort();
		requester.setInteractionTask(this);
		RecallService.getInstance().cancel(requester, CancelReason.CANCELLED);
		onInteractionStart();

		task = ThreadPoolManager.getInstance().scheduleAtFixedRate(new Runnable() {

			@Override
			public void run() {
				if (!isInProgress())
					return;
				boolean stopTask = !requester.isOnline() || onInteraction();
				if (stopTask)
					stop();
			}

		}, delay, interval);
		if (!isInProgress()) // aborted by another thread before the task was assigned
			task.cancel(false);
	}

	/**
	 * Stop current interaction
	 */
	public void stop() {
		if (end())
			onInteractionFinish();
	}

	/**
	 * Abort current interaction
	 */
	public void abort() {
		if (end()) {
			onInteractionAbort();
			onInteractionFinish();
		}
	}

	/**
	 * @return True for the first caller only, since a task can be aborted by one thread while another one is about to finish it
	 */
	private boolean end() {
		if (!ended.compareAndSet(false, true))
			return false;
		if (requester.getInteractionTask() == this)
			requester.setInteractionTask(null);
		if (task != null)
			task.cancel(false);
		return true;
	}

	/**
	 * @return true or false
	 */
	public boolean isInProgress() {
		return !ended.get();
	}
}
