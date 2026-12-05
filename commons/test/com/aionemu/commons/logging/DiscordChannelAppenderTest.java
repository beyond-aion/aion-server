package com.aionemu.commons.logging;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import com.aionemu.commons.utils.NetworkUtils;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

public class DiscordChannelAppenderTest {

	@Test
	void wrapsSingleAndMultiLineHexDumps() {
		assertWrapped(1);
		assertWrapped(16);
		assertWrapped(17);
		assertWrapped(48);
	}

	@Test
	void wrapsHexDumpWithSurroundingTextAndSpecialReplacementChars() {
		byte[] bytes = "0123456789$abc\\$0".getBytes();
		ByteBuf buf = Unpooled.wrappedBuffer(bytes);
		String hex = NetworkUtils.toHex(buf);
		String msg = "Unexpected packet:\n" + hex + "\nAfter hex";

		String result = DiscordChannelAppender.HEX_DUMP_PATTERN.matcher(msg).replaceAll("```\n$0\n```");

		assertEquals("Unexpected packet:\n```\n" + hex + "\n```\nAfter hex", result);
	}

	@Test
	void ignoresNonHexLines() {
		String shortLine = "0000: " + "a".repeat(51);
		String longLine = "0000: " + "a".repeat(68);
		String midLinePrefix = "prefix 0000: " + "a".repeat(67);
		String nonHexOffset = "000G: " + "a".repeat(67);

		assertFalse(DiscordChannelAppender.HEX_DUMP_PATTERN.matcher(shortLine).find());
		assertFalse(DiscordChannelAppender.HEX_DUMP_PATTERN.matcher(longLine).find());
		assertFalse(DiscordChannelAppender.HEX_DUMP_PATTERN.matcher(midLinePrefix).find());
		assertFalse(DiscordChannelAppender.HEX_DUMP_PATTERN.matcher(nonHexOffset).find());

		String validFirstInvalidSecond = "0000: " + "a".repeat(67) + "\n" + nonHexOffset;
		assertEquals("```\n0000: " + "a".repeat(67) + "\n```\n" + nonHexOffset,
			DiscordChannelAppender.HEX_DUMP_PATTERN.matcher(validFirstInvalidSecond).replaceAll("```\n$0\n```"));
	}

	private static void assertWrapped(int byteCount) {
		byte[] bytes = new byte[byteCount];
		for (int i = 0; i < byteCount; i++)
			bytes[i] = (byte) (0x20 + (i % 95));
		String hex = NetworkUtils.toHex(Unpooled.wrappedBuffer(bytes));
		String result = DiscordChannelAppender.HEX_DUMP_PATTERN.matcher(hex).replaceAll("```\n$0\n```");
		assertEquals("```\n" + hex + "\n```", result);
	}
}
