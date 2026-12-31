package com.aionemu.commons.network.netty;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;

public class FlushCoalescingHandlerTest {

	private static final int INTERVAL_MILLIS = 2;
	private static final long INTERVAL_NANOS = TimeUnit.MILLISECONDS.toNanos(INTERVAL_MILLIS);

	private EmbeddedChannel channel;
	private int flushes;

	@BeforeEach
	public void connect() {
		channel = new EmbeddedChannel(new ChannelOutboundHandlerAdapter() {

			@Override
			public void flush(ChannelHandlerContext ctx) {
				flushes++;
				ctx.flush();
			}
		}, new FlushCoalescingHandler(INTERVAL_MILLIS));
		channel.freezeTime();
		advance(10_000_000);
	}

	@AfterEach
	public void close() {
		channel.finishAndReleaseAll();
	}

	private void send(Object message) {
		channel.writeAndFlush(message);
	}

	private void advance(long nanos) {
		channel.advanceTimeBy(nanos, TimeUnit.NANOSECONDS);
		channel.runScheduledPendingTasks();
	}

	@Test
	public void sendsSinglePacketsImmediately() {
		for (int i = 0; i < 3; i++) {
			send(i);
			assertEquals(i, (Integer) channel.readOutbound());
			advance(INTERVAL_NANOS);
		}
		assertEquals(3, flushes);
	}

	@Test
	public void sendsFollowingPacketsTogetherAndInOrder() {
		for (int i = 0; i < 100; i++)
			send(i);
		assertEquals(0, (Integer) channel.readOutbound());
		assertNull(channel.readOutbound());
		advance(INTERVAL_NANOS - 1);
		assertNull(channel.readOutbound());
		advance(1);
		for (int i = 1; i < 100; i++)
			assertEquals(i, (Integer) channel.readOutbound());
		assertEquals(2, flushes);
	}

	@Test
	public void sendsEveryPacketImmediatelyWithoutInterval() {
		channel.pipeline().replace(FlushCoalescingHandler.class, null, new FlushCoalescingHandler(0));
		for (int i = 0; i < 3; i++) {
			send(i);
			assertEquals(i, (Integer) channel.readOutbound());
		}
		assertEquals(3, flushes);
	}

	@Test
	public void keepsSendingAfterADelayedFlush() {
		for (int i = 0; i < 10; i++) {
			send(i);
			send(-i);
			advance(INTERVAL_NANOS);
			assertEquals(i, (Integer) channel.readOutbound());
			assertEquals(-i, (Integer) channel.readOutbound());
		}
	}

	@Test
	public void sendsWaitingPacketsBeforeClosing() {
		send(1);
		send(2);
		channel.close();
		assertFalse(channel.isOpen());
		assertEquals(1, (Integer) channel.readOutbound());
		assertEquals(2, (Integer) channel.readOutbound());
		advance(INTERVAL_NANOS); // the timer finds nothing left to flush
		assertEquals(2, flushes);
	}

	@Test
	public void doesNotFlushAfterHandlerRemoved() {
		send(1);
		send(2);
		channel.pipeline().remove(FlushCoalescingHandler.class);
		advance(INTERVAL_NANOS);
		assertEquals(1, flushes);
	}

	@Test
	public void keepsFlushingAfterSyncFlushException() {
		boolean[] failNextFlush = { false };
		EmbeddedChannel ch = new EmbeddedChannel(new ChannelOutboundHandlerAdapter() {

			@Override
			public void flush(ChannelHandlerContext ctx) {
				if (failNextFlush[0]) {
					failNextFlush[0] = false;
					throw new RuntimeException("boom");
				}
				ctx.flush();
			}
		}, new FlushCoalescingHandler(INTERVAL_MILLIS));
		try {
			ch.freezeTime();
			ch.advanceTimeBy(10_000_000, TimeUnit.NANOSECONDS);
			ch.writeAndFlush(1);
			assertEquals(1, (Integer) ch.readOutbound());

			failNextFlush[0] = true;
			ch.writeAndFlush(2);
			ch.advanceTimeBy(INTERVAL_NANOS, TimeUnit.NANOSECONDS);
			ch.runScheduledPendingTasks();
			assertThrows(RuntimeException.class, ch::checkException);

			ch.writeAndFlush(3);
			ch.advanceTimeBy(INTERVAL_NANOS, TimeUnit.NANOSECONDS);
			ch.runScheduledPendingTasks();
			assertEquals(2, (Integer) ch.readOutbound());
			assertEquals(3, (Integer) ch.readOutbound());
		} finally {
			ch.finishAndReleaseAll();
		}
	}
}
