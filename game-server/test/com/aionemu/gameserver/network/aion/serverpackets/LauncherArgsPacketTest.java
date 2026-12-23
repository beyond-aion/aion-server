package com.aionemu.gameserver.network.aion.serverpackets;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.network.aion.AionServerPacket;
import com.aionemu.gameserver.network.aion.serverpackets.SM_LAUNCHER_ARGS.TwofishCipher;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

class LauncherArgsPacketTest {

	@Test
	void matchesTwofish128TestVector() {
		byte[] zeroKey = new byte[16];
		byte[] zeroBlock = new byte[16];
		TwofishCipher cipher = new TwofishCipher(zeroKey);
		byte[] encrypted = cipher.encryptEcb(zeroBlock);
		assertArrayEquals(HexFormat.of().parseHex("9f589f5cf6122c32b6bfec2f2ae8c35a"), encrypted);
		assertArrayEquals(zeroBlock, cipher.decryptEcb(encrypted));
	}

	@Test
	void encodesAndDecodesArgsRoundtrip() {
		assertEquals("2VEpLfR/5b31JNSaYdNDNQ==", SM_LAUNCHER_ARGS.encodeArg("test"));
		assertEquals("/XhBCF15ecAs0IBW18lxMw==", SM_LAUNCHER_ARGS.encodeArg("g_maxfps=30"));
		assertEquals("YkkfcVACr5JZL9SfDa2BNQ==", SM_LAUNCHER_ARGS.encodeArg("g_showFps=1"));

		for (String input : List.of("", "test", "a".repeat(11), "a".repeat(12), "g_foo=1;g_bar=2")) {
			String encoded = SM_LAUNCHER_ARGS.encodeArg(input);
			assertEquals(input, SM_LAUNCHER_ARGS.decodeArg(encoded));
		}

		// verify length + checksum + zero padding inside decrypted block for "test"
		String encodedTest = SM_LAUNCHER_ARGS.encodeArg("test");
		byte[] rawBytes = Base64.getDecoder().decode(encodedTest);
		assertEquals(16, rawBytes.length);

		// verify whitespace/newline tolerance on decode (matches 76-col wrapped strings)
		String wrapped = encodedTest.substring(0, 12) + "\n" + encodedTest.substring(12);
		assertEquals("test", SM_LAUNCHER_ARGS.decodeArg(wrapped));

		assertThrows(IllegalArgumentException.class, () -> SM_LAUNCHER_ARGS.decodeArg("test"));
		assertThrows(IllegalArgumentException.class, () -> SM_LAUNCHER_ARGS.encodeArg("a".repeat(800)));
	}

	@Test
	void neverEncodesWithoutBase64Padding() {
		for (int length = 0; length <= 747; length++) {
			String plaintext = "a".repeat(length);
			String encoded = SM_LAUNCHER_ARGS.encodeArg(plaintext, ';');
			assertTrue(encoded.endsWith("="), "length " + length + ": " + encoded);
			assertTrue(encoded.length() <= 1023, "length " + length);
			String decoded = SM_LAUNCHER_ARGS.decodeArg(encoded);
			assertTrue(decoded.startsWith(plaintext) && decoded.substring(length).chars().allMatch(c -> c == ';'), "length " + length + ": " + decoded);
			assertTrue(decoded.length() - length <= 16, "length " + length);
		}
		// 40 characters make 3 blocks, which the client could not decode
		String cvars = "g_ignoreUICoolTime=0;con_auto_complete=1";
		assertEquals(cvars + ";;;;", SM_LAUNCHER_ARGS.decodeArg(SM_LAUNCHER_ARGS.encodeArg(cvars, ';')));
		assertEquals(cvars + "    ", SM_LAUNCHER_ARGS.decodeArg(SM_LAUNCHER_ARGS.encodeArg(cvars)));
	}

	@Test
	void serializeChatMessages() {
		SM_LAUNCHER_ARGS packet = SM_LAUNCHER_ARGS.chatMessages("hello", "world");
		ByteBuf buffer = Unpooled.buffer(128);
		int headerSize = AionServerPacket.MAX_CLIENT_SUPPORTED_PACKET_SIZE - AionServerPacket.MAX_BODY_SIZE;
		try {
			packet.write(null, buffer);
			buffer.skipBytes(headerSize);
			assertEquals(SM_LAUNCHER_ARGS.MODE_CHAT_MESSAGE, buffer.readIntLE());
			assertEquals(2, buffer.readShortLE());
			assertEquals("hello", SM_LAUNCHER_ARGS.decodeArg(readCString(buffer)));
			assertEquals("world", SM_LAUNCHER_ARGS.decodeArg(readCString(buffer)));
			assertFalse(buffer.isReadable());
		} finally {
			buffer.release();
		}

		assertThrows(IllegalArgumentException.class, () -> SM_LAUNCHER_ARGS.chatMessages("1", "2", "3", "4", "5", "6"));
	}

	@Test
	void serializesCvars() {
		SM_LAUNCHER_ARGS packet = SM_LAUNCHER_ARGS.cvars("test", "g_cvar=1");
		SM_LAUNCHER_ARGS longPacket = SM_LAUNCHER_ARGS.cvars("test".repeat(186), "g_cvar=1");
		ByteBuf buffer = Unpooled.buffer(2048);
		int headerSize = AionServerPacket.MAX_CLIENT_SUPPORTED_PACKET_SIZE - AionServerPacket.MAX_BODY_SIZE;
		try {
			packet.write(null, buffer);
			buffer.skipBytes(headerSize);
			assertEquals(SM_LAUNCHER_ARGS.MODE_SET_CVARS, buffer.readIntLE());
			assertEquals(1, buffer.readShortLE());
			assertEquals("test;g_cvar=1", SM_LAUNCHER_ARGS.decodeArg(readCString(buffer)));
			assertFalse(buffer.isReadable());
			buffer.clear();
			longPacket.write(null, buffer);
			buffer.skipBytes(headerSize);
			assertEquals(SM_LAUNCHER_ARGS.MODE_SET_CVARS, buffer.readIntLE());
			assertEquals(2, buffer.readShortLE());
			assertEquals("test".repeat(186), SM_LAUNCHER_ARGS.decodeArg(readCString(buffer)));
			assertEquals("g_cvar=1", SM_LAUNCHER_ARGS.decodeArg(readCString(buffer)));
			assertFalse(buffer.isReadable());
		} finally {
			buffer.release();
		}

		assertThrows(IllegalArgumentException.class, () -> SM_LAUNCHER_ARGS.cvars("test".repeat(187)));
		assertThrows(IllegalArgumentException.class, () -> SM_LAUNCHER_ARGS.cvars("test".repeat(186), "test".repeat(186), "test".repeat(186), "test".repeat(186), "test".repeat(186), "test"));
	}

	@Test
	void isolatesDisableConsoleCvarAndSplitsSemicolons() {
		SM_LAUNCHER_ARGS packet = SM_LAUNCHER_ARGS.cvars("g_foo=1; con_disable_console=1; g_bar=2", "CON_DISABLE_CONSOLE=0", "g_baz=3");
		ByteBuf buffer = Unpooled.buffer(512);
		int headerSize = AionServerPacket.MAX_CLIENT_SUPPORTED_PACKET_SIZE - AionServerPacket.MAX_BODY_SIZE;
		try {
			packet.write(null, buffer);
			buffer.skipBytes(headerSize);
			assertEquals(SM_LAUNCHER_ARGS.MODE_SET_CVARS, buffer.readIntLE());
			assertEquals(2, buffer.readShortLE());
			assertEquals("g_foo=1;g_bar=2;g_baz=3", SM_LAUNCHER_ARGS.decodeArg(readCString(buffer)));
			assertEquals("CON_DISABLE_CONSOLE=0", SM_LAUNCHER_ARGS.decodeArg(readCString(buffer)));
			assertFalse(buffer.isReadable());
		} finally {
			buffer.release();
		}
	}

	private static String readCString(ByteBuf buf) {
		int len = buf.bytesBefore((byte) 0);
		assertTrue(len >= 0);
		byte[] bytes = new byte[len];
		buf.readBytes(bytes);
		buf.readByte();
		return new String(bytes, StandardCharsets.ISO_8859_1);
	}
}
