package com.aionemu.gameserver.utils;

import java.util.function.Consumer;

/**
 * Runs at most one request per interval. A request that comes too early runs when the interval ends, unless a newer one replaces it.
 * 
 * @author Birthright
 */
public class RequestThrottle {

	private final Consumer<Runnable> intervalScheduler;
	private boolean isIntervalRunning;
	private Runnable waitingRequest;

	public RequestThrottle(long intervalMillis) {
		this(intervalEnd -> ThreadPoolManager.getInstance().schedule(intervalEnd, intervalMillis));
	}

	RequestThrottle(Consumer<Runnable> intervalScheduler) {
		this.intervalScheduler = intervalScheduler;
	}

	public void submit(Runnable request) {
		synchronized (this) {
			if (isIntervalRunning) {
				waitingRequest = request;
				return;
			}
			isIntervalRunning = true;
		}
		run(request);
	}

	private void onIntervalEnd() {
		Runnable request;
		synchronized (this) {
			request = waitingRequest;
			waitingRequest = null;
			if (request == null) {
				isIntervalRunning = false;
				return;
			}
		}
		run(request);
	}

	private void run(Runnable request) {
		intervalScheduler.accept(this::onIntervalEnd); // before the request, so that a failing one doesn't block all later ones
		request.run();
	}
}
