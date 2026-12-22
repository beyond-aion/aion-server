package com.aionemu.commons.network.netty;

import java.util.*;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.util.concurrent.AbstractScheduledEventExecutor;
import io.netty.util.concurrent.EventExecutor;

/**
 * Sends a packet immediately if the last one was sent at least a millisecond ago. Otherwise it waits for the rest of that millisecond and is sent
 * together with all packets written meanwhile. In a crowd, every player receives thousands of packets per second, and one system call for each of
 * them keeps the network threads so busy that packets wait much longer than that.
 */
public class FlushCoalescingHandler extends ChannelOutboundHandlerAdapter {

	private static final Logger log = LoggerFactory.getLogger(FlushCoalescingHandler.class);
	static final long INTERVAL_NANOS = TimeUnit.MILLISECONDS.toNanos(1);

	private static final Map<EventExecutor, DelayedFlushes> delayedFlushesByEventLoop = Collections.synchronizedMap(new WeakHashMap<>());

	private ChannelHandlerContext ctx;
	private DelayedFlushes delayedFlushes;
	private long lastFlushNanos;
	private boolean isFlushPending;

	@Override
	public void handlerAdded(ChannelHandlerContext ctx) {
		this.ctx = ctx;
		delayedFlushes = delayedFlushesByEventLoop.computeIfAbsent(ctx.executor(), _ -> new DelayedFlushes());
		lastFlushNanos = nanoTime() - INTERVAL_NANOS;
	}

	@Override
	public void handlerRemoved(ChannelHandlerContext ctx) {
		isFlushPending = false;
	}

	@Override
	public void flush(ChannelHandlerContext ctx) {
		if (isFlushPending)
			return;
		isFlushPending = true;
		long delayNanos = lastFlushNanos + INTERVAL_NANOS - nanoTime();
		if (delayNanos <= 0)
			flushPending();
		else
			delayedFlushes.add(this, delayNanos);
	}

	@Override
	public void close(ChannelHandlerContext ctx, ChannelPromise promise) {
		flushPending();
		ctx.close(promise);
	}

	private void flushPending() {
		if (!isFlushPending)
			return;
		isFlushPending = false;
		lastFlushNanos = nanoTime();
		ctx.flush();
	}

	private long nanoTime() {
		return ((AbstractScheduledEventExecutor) ctx.executor()).ticker().nanoTime();
	}

	/**
	 * The channels of an event loop that wait to be flushed. They share one timer, since a timer per channel costs as much as it saves.
	 */
	private static class DelayedFlushes implements Runnable {

		private List<FlushCoalescingHandler> handlers = new ArrayList<>();
		private List<FlushCoalescingHandler> flushedHandlers = new ArrayList<>();

		void add(FlushCoalescingHandler handler, long delayNanos) {
			handlers.add(handler);
			if (handlers.size() == 1)
				handler.ctx.executor().schedule(this, delayNanos, TimeUnit.NANOSECONDS);
		}

		@Override
		public void run() {
			List<FlushCoalescingHandler> handlersToFlush = handlers;
			handlers = flushedHandlers; // flushing can cause new packets to be written
			try {
				for (FlushCoalescingHandler handler : handlersToFlush) {
					try {
						handler.flushPending();
					} catch (Throwable t) {
						log.error("Failed to flush coalesced writes for {}", handler.ctx.channel(), t);
					}
				}
			} finally {
				handlersToFlush.clear();
				flushedHandlers = handlersToFlush;
			}
		}
	}
}
