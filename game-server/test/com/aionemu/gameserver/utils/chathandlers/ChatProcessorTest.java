package com.aionemu.gameserver.utils.chathandlers;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;

import org.junit.jupiter.api.Test;

public class ChatProcessorTest {

	private static String[] regexSplit(String params) {
		if (params == null || params.trim().isEmpty())
			return new String[0];
		return params.trim().split(" +(?=[^\\]]*(\\[|$))");
	}

	@Test
	public void keepsLinksInOnePiece() {
		assertArrayEquals(new String[] { "add", "[item:100000001;ver6;;;;]", "5" },
			ChatProcessor.getParamsFromString("  add   [item:100000001;ver6;;;;]  5 "));
		assertArrayEquals(new String[] { "[a b]", "[c  d]" }, ChatProcessor.getParamsFromString(" [a b] [c  d]"));
		assertArrayEquals(new String[0], ChatProcessor.getParamsFromString("   "));
		assertArrayEquals(new String[0], ChatProcessor.getParamsFromString(null));
	}

	@Test
	public void splitsLikeTheFormerRegex() {
		Random random = new Random(1);
		char[] alphabet = { 'a', 'b', ' ', ' ', '[', ']', '\t' };
		for (int n = 0; n < 200_000; n++) {
			char[] chars = new char[random.nextInt(16)];
			for (int i = 0; i < chars.length; i++)
				chars[i] = alphabet[random.nextInt(alphabet.length)];
			String params = new String(chars);
			assertArrayEquals(regexSplit(params), ChatProcessor.getParamsFromString(params), () -> "'" + params + "'");
		}
	}

	@Test
	public void staysFastOnLongInput() {
		String params = "a ".repeat(8000) + "]";
		long start = System.nanoTime();
		assertEquals(1, ChatProcessor.getParamsFromString(params).length);
		assertTrue(System.nanoTime() - start < 50_000_000L);
	}
}
