package com.aionemu.gameserver.network.aion.serverpackets;

import java.nio.charset.StandardCharsets;
import java.util.*;

import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.AionServerPacket;

/**
 * Sends encoded launcher arguments to the client (up to 5 entries).
 * <p>
 * The client then processes them the following ways:
 * <ul>
 * <li>{@code mode = 0} ({@link #MODE_CHAT_MESSAGE}): decodes each entry and prints it to the client chat window.</li>
 * <li>{@code mode = 1} ({@link #MODE_SET_CVARS}): decodes each entry as semicolon-separated {@code cvar=value} pairs and updates matching client CVars.</li>
 * </ul>
 */
public class SM_LAUNCHER_ARGS extends AionServerPacket {

	static final int MODE_CHAT_MESSAGE = 0;
	static final int MODE_SET_CVARS = 1;
	private static final int MAX_PARTS = 5; // the client does not read more than five parts
	private static final int MAX_PART_BYTES = 1023; // client buffer limit per part (1024 bytes including null terminator)
	private static final int MAX_DECODED_PART_BYTES = (((MAX_PART_BYTES / 4) * 3) & ~15) - 5; // max plaintext bytes per part (747)

	private static final byte[] KEY = { (byte) 0xCC, 0x01, 0x3F, 0x4E, (byte) 0xEA, 0x10, 0x21, (byte) 0xFB, 0x5D, (byte) 0xB7, (byte) 0x99, 0x5C, 0x74,
		(byte) 0x9E, (byte) 0xD9, (byte) 0xA3 };
	private static final TwofishCipher CIPHER = new TwofishCipher(KEY);

	private final int mode;
	private final List<String> encodedArgs;

	private SM_LAUNCHER_ARGS(int mode, List<String> args) {
		this.mode = mode;
		// the client skips empty cvar entries, and trailing spaces in chat don't show
		char filler = mode == MODE_SET_CVARS ? ';' : ' ';
		this.encodedArgs = args.stream().map(arg -> encodeArg(arg, filler)).toList();
	}

	public static SM_LAUNCHER_ARGS chatMessages(String... messages) {
		if (messages.length > MAX_PARTS)
			throw new IllegalArgumentException("Up to " + MAX_PARTS + " messages can be sent in one packet (" + messages.length + " passed)");
		return new SM_LAUNCHER_ARGS(MODE_CHAT_MESSAGE, List.of(messages));
	}

	public static SM_LAUNCHER_ARGS cvars(List<String> cvars) {
		return new SM_LAUNCHER_ARGS(MODE_SET_CVARS, mergeCvars(cvars));
	}

	public static SM_LAUNCHER_ARGS cvars(String... cvars) {
		return cvars(Arrays.asList(cvars));
	}

	/**
	 * @return Packed cvar parts to fit optimally into one packet, with con_disable_console isolated in its own final part (if present)
	 * @throws IllegalArgumentException if a single cvar exceeds {@code MAX_DECODED_PART_BYTES} or the result exceeds {@code MAX_PARTS}
	 */
	private static List<String> mergeCvars(List<String> cvars) {
		if (cvars.isEmpty())
			return List.of();
		List<String> mergedCvars = new ArrayList<>(MAX_PARTS);
		StringBuilder current = new StringBuilder(MAX_DECODED_PART_BYTES);
		String disableConsoleCvar = null;
		for (String entry : cvars) {
			for (String cvar : entry.trim().split("\\s*;\\s*")) {
				if (cvar.isEmpty())
					continue;
				if (cvar.length() > MAX_DECODED_PART_BYTES)
					throw new IllegalArgumentException("Single cvar exceeds maximum decoded part size: " + cvar);
				if (cvar.toLowerCase(Locale.ROOT).startsWith("con_disable_console")) {
					disableConsoleCvar = cvar;
					continue;
				}
				if (!current.isEmpty() && current.length() + 1 + cvar.length() > MAX_DECODED_PART_BYTES) {
					mergedCvars.add(current.toString());
					current.setLength(0);
				}
				if (!current.isEmpty())
					current.append(';');
				current.append(cvar);
			}
		}
		if (!current.isEmpty())
			mergedCvars.add(current.toString());
		// toggling the console must happen in its own part, otherwise it can be unreliable or even crash the client
		if (disableConsoleCvar != null)
			mergedCvars.add(disableConsoleCvar);
		if (mergedCvars.size() > MAX_PARTS)
			throw new IllegalArgumentException("Too many cvars for one packet: " + mergedCvars);
		return mergedCvars;
	}

	public static String encodeArg(String plaintext) {
		return encodeArg(plaintext, ' ');
	}

	/**
	 * The client fails to decode an arg whose base64 form ends without '=' padding (ciphertext of 3, 6, 9... blocks): it reads past
	 * the end of the string, applies nothing and may crash. Such plaintext is lengthened with the filler until it takes one more block.
	 */
	static String encodeArg(String plaintext, char filler) {
		if (encryptedLength(plaintext.length()) % 3 == 0) {
			int length = plaintext.length();
			while (encryptedLength(length) % 3 == 0)
				length++;
			plaintext += String.valueOf(filler).repeat(length - plaintext.length());
		}
		byte[] raw = plaintext.getBytes(StandardCharsets.ISO_8859_1);
		int sum = 0;
		for (byte b : raw)
			sum += b;
		int payloadLen = raw.length + 1;
		int totalLen = (4 + payloadLen + 15) & ~15;
		byte[] plain = new byte[totalLen];
		writeIntLE(plain, 0, payloadLen);
		System.arraycopy(raw, 0, plain, 4, raw.length);
		plain[4 + raw.length] = (byte) -sum;

		byte[] encrypted = CIPHER.encryptEcb(plain);
		String base64 = Base64.getEncoder().encodeToString(encrypted);
		if (base64.length() > MAX_PART_BYTES)
			throw new IllegalArgumentException("Encoded arg exceeds " + MAX_PART_BYTES + " bytes: " + base64.length());
		return base64;
	}

	private static int encryptedLength(int plaintextLength) {
		return (4 + plaintextLength + 1 + 15) & ~15; // payload length, text, checksum
	}

	public static String decodeArg(String encoded) {
		if (encoded == null)
			throw new IllegalArgumentException("Encoded launcher arg must not be null");
		byte[] ciphertext = Base64.getMimeDecoder().decode(encoded);
		if (ciphertext.length == 0 || (ciphertext.length & 0xF) != 0)
			throw new IllegalArgumentException("Invalid encrypted launcher arg length: " + ciphertext.length);
		byte[] plain = CIPHER.decryptEcb(ciphertext);
		int payloadLen = readIntLE(plain, 0);
		if (payloadLen < 1 || payloadLen + 4 > plain.length || plain.length - 16 >= payloadLen + 4)
			throw new IllegalArgumentException("Invalid launcher arg payload length: " + payloadLen);
		int sum = 0;
		for (int i = 0; i < payloadLen; i++)
			sum += plain[4 + i];
		if ((sum & 0xFF) != 0)
			throw new IllegalArgumentException("Invalid launcher arg checksum");
		return new String(plain, 4, payloadLen - 1, StandardCharsets.ISO_8859_1);
	}

	@Override
	protected void writeImpl(AionConnection con) {
		writeD(mode);
		writeH(encodedArgs.size());
		for (String base64Arg : encodedArgs) {
			writeB(base64Arg.getBytes(StandardCharsets.ISO_8859_1));
			writeC(0);
		}
	}

	private static void writeIntLE(byte[] dst, int off, int value) {
		dst[off] = (byte) value;
		dst[off + 1] = (byte) (value >>> 8);
		dst[off + 2] = (byte) (value >>> 16);
		dst[off + 3] = (byte) (value >>> 24);
	}

	private static int readIntLE(byte[] src, int off) {
		return (src[off] & 0xFF) | ((src[off + 1] & 0xFF) << 8) | ((src[off + 2] & 0xFF) << 16) | ((src[off + 3] & 0xFF) << 24);
	}

	/**
	 * Minimal Twofish-128 block cipher (ECB mode) for launcher argument encoding.
	 */
	static final class TwofishCipher {

		private static final int MDS_GF_POLY = 0x169;
		private static final int RS_GF_POLY = 0x14D;
		private static final int SK_STEP = 0x02020202;
		private static final int SK_BUMP = 0x01010101;
		private static final int SK_ROTL = 9;
		private static final int[] Q0 = new int[256];
		private static final int[] Q1 = new int[256];

		static {
			int[][] t0 = {
				{ 0x8, 0x1, 0x7, 0xD, 0x6, 0xF, 0x3, 0x2, 0x0, 0xB, 0x5, 0x9, 0xE, 0xC, 0xA, 0x4 },
				{ 0xE, 0xC, 0xB, 0x8, 0x1, 0x2, 0x3, 0x5, 0xF, 0x4, 0xA, 0x6, 0x7, 0x0, 0x9, 0xD },
				{ 0xB, 0xA, 0x5, 0xE, 0x6, 0xD, 0x9, 0x0, 0xC, 0x8, 0xF, 0x3, 0x2, 0x4, 0x7, 0x1 },
				{ 0xD, 0x7, 0xF, 0x4, 0x1, 0x2, 0x6, 0xE, 0x9, 0xB, 0x3, 0x0, 0x8, 0x5, 0xC, 0xA }
			};
			int[][] t1 = {
				{ 0x2, 0x8, 0xB, 0xD, 0xF, 0x7, 0x6, 0xE, 0x3, 0x1, 0x9, 0x4, 0x0, 0xA, 0xC, 0x5 },
				{ 0x1, 0xE, 0x2, 0xB, 0x4, 0xC, 0x3, 0x7, 0x6, 0xD, 0xA, 0x5, 0xF, 0x9, 0x0, 0x8 },
				{ 0x4, 0xC, 0x7, 0x5, 0x1, 0x6, 0x9, 0xA, 0x0, 0xE, 0xD, 0x8, 0x2, 0xB, 0x3, 0xF },
				{ 0xB, 0x9, 0x5, 0x1, 0xC, 0x3, 0xD, 0xE, 0x6, 0x4, 0x7, 0xF, 0x2, 0x0, 0x8, 0xA }
			};
			for (int x = 0; x < 256; x++) {
				Q0[x] = computeQ(t0, x);
				Q1[x] = computeQ(t1, x);
			}
		}

		private static int computeQ(int[][] t, int x) {
			int a0 = x >>> 4;
			int b0 = x & 0xF;
			int a1 = a0 ^ b0;
			int b1 = a0 ^ ror4(b0) ^ ((8 * a0) & 0xF);
			int a2 = t[0][a1];
			int b2 = t[1][b1];
			int a3 = a2 ^ b2;
			int b3 = a2 ^ ror4(b2) ^ ((8 * a2) & 0xF);
			int a4 = t[2][a3];
			int b4 = t[3][b3];
			return (b4 << 4) | a4;
		}

		private static int ror4(int x) {
			return (x >>> 1) | ((x & 1) << 3);
		}

		private final int[] subKeys = new int[40];
		private final int[] sBox = new int[4 * 256];

		TwofishCipher(byte[] key) {
			if (key.length != 16)
				throw new IllegalArgumentException("Expected 128-bit Twofish key");
			int[] k32 = new int[4];
			int[] me = new int[2];
			int[] mo = new int[2];
			int[] sKey = new int[2];
			for (int i = 0; i < 4; i++)
				k32[i] = readIntLE(key, i * 4);
			for (int i = 0; i < 2; i++) {
				int k0 = k32[2 * i];
				int k1 = k32[2 * i + 1];
				me[i] = k0;
				mo[i] = k1;
				sKey[i] = rsMdsEncode(k0, k1);
			}
			for (int i = 0; i < 20; i++) {
				int a = h128(i * SK_STEP, me);
				int b = Integer.rotateLeft(h128(i * SK_STEP + SK_BUMP, mo), 8);
				subKeys[2 * i] = a + b;
				subKeys[2 * i + 1] = Integer.rotateLeft(a + 2 * b, SK_ROTL);
			}
			int s0 = sKey[0];
			int s1 = sKey[1];
			for (int i = 0; i < 256; i++) {
				int b0 = Q1[Q0[Q0[i] ^ (s0 & 0xFF)] ^ (s1 & 0xFF)];
				int b1 = Q0[Q0[Q1[i] ^ ((s0 >>> 8) & 0xFF)] ^ ((s1 >>> 8) & 0xFF)];
				int b2 = Q1[Q1[Q0[i] ^ ((s0 >>> 16) & 0xFF)] ^ ((s1 >>> 16) & 0xFF)];
				int b3 = Q0[Q1[Q1[i] ^ ((s0 >>> 24) & 0xFF)] ^ ((s1 >>> 24) & 0xFF)];
				sBox[i] = mds(b0, 0x01, 0x5B, 0xEF, 0xEF);
				sBox[256 + i] = mds(b1, 0xEF, 0xEF, 0x5B, 0x01);
				sBox[512 + i] = mds(b2, 0x5B, 0xEF, 0x01, 0xEF);
				sBox[768 + i] = mds(b3, 0x5B, 0x01, 0xEF, 0x5B);
			}
		}

		byte[] encryptEcb(byte[] input) {
			if ((input.length & 0xF) != 0)
				throw new IllegalArgumentException("Input length must be a multiple of 16");
			byte[] output = new byte[input.length];
			for (int off = 0; off < input.length; off += 16)
				encryptBlock(input, off, output, off);
			return output;
		}

		byte[] decryptEcb(byte[] input) {
			if ((input.length & 0xF) != 0)
				throw new IllegalArgumentException("Input length must be a multiple of 16");
			byte[] output = new byte[input.length];
			for (int off = 0; off < input.length; off += 16)
				decryptBlock(input, off, output, off);
			return output;
		}

		void encryptBlock(byte[] in, int inOff, byte[] out, int outOff) {
			int x0 = readIntLE(in, inOff) ^ subKeys[0];
			int x1 = readIntLE(in, inOff + 4) ^ subKeys[1];
			int x2 = readIntLE(in, inOff + 8) ^ subKeys[2];
			int x3 = readIntLE(in, inOff + 12) ^ subKeys[3];

			int k = 8;
			for (int r = 0; r < 8; r++) {
				int t0 = g(x0);
				int t1 = g(Integer.rotateLeft(x1, 8));
				x2 = Integer.rotateRight(x2 ^ (t0 + t1 + subKeys[k++]), 1);
				x3 = Integer.rotateLeft(x3, 1) ^ (t0 + 2 * t1 + subKeys[k++]);

				t0 = g(x2);
				t1 = g(Integer.rotateLeft(x3, 8));
				x0 = Integer.rotateRight(x0 ^ (t0 + t1 + subKeys[k++]), 1);
				x1 = Integer.rotateLeft(x1, 1) ^ (t0 + 2 * t1 + subKeys[k++]);
			}

			writeIntLE(out, outOff, x2 ^ subKeys[4]);
			writeIntLE(out, outOff + 4, x3 ^ subKeys[5]);
			writeIntLE(out, outOff + 8, x0 ^ subKeys[6]);
			writeIntLE(out, outOff + 12, x1 ^ subKeys[7]);
		}

		void decryptBlock(byte[] in, int inOff, byte[] out, int outOff) {
			int x2 = readIntLE(in, inOff) ^ subKeys[4];
			int x3 = readIntLE(in, inOff + 4) ^ subKeys[5];
			int x0 = readIntLE(in, inOff + 8) ^ subKeys[6];
			int x1 = readIntLE(in, inOff + 12) ^ subKeys[7];

			int k = 39;
			for (int r = 0; r < 8; r++) {
				int t0 = g(x2);
				int t1 = g(Integer.rotateLeft(x3, 8));
				x1 = Integer.rotateRight(x1 ^ (t0 + 2 * t1 + subKeys[k--]), 1);
				x0 = Integer.rotateLeft(x0, 1) ^ (t0 + t1 + subKeys[k--]);

				t0 = g(x0);
				t1 = g(Integer.rotateLeft(x1, 8));
				x3 = Integer.rotateRight(x3 ^ (t0 + 2 * t1 + subKeys[k--]), 1);
				x2 = Integer.rotateLeft(x2, 1) ^ (t0 + t1 + subKeys[k--]);
			}

			writeIntLE(out, outOff, x0 ^ subKeys[0]);
			writeIntLE(out, outOff + 4, x1 ^ subKeys[1]);
			writeIntLE(out, outOff + 8, x2 ^ subKeys[2]);
			writeIntLE(out, outOff + 12, x3 ^ subKeys[3]);
		}

		private int g(int x) {
			return sBox[x & 0xFF]
				^ sBox[256 + ((x >>> 8) & 0xFF)]
				^ sBox[512 + ((x >>> 16) & 0xFF)]
				^ sBox[768 + ((x >>> 24) & 0xFF)];
		}

		private static int h128(int x, int[] l) {
			int l0 = l[0];
			int l1 = l[1];
			int b0 = Q1[Q0[Q0[x & 0xFF] ^ (l1 & 0xFF)] ^ (l0 & 0xFF)];
			int b1 = Q0[Q0[Q1[(x >>> 8) & 0xFF] ^ ((l1 >>> 8) & 0xFF)] ^ ((l0 >>> 8) & 0xFF)];
			int b2 = Q1[Q1[Q0[(x >>> 16) & 0xFF] ^ ((l1 >>> 16) & 0xFF)] ^ ((l0 >>> 16) & 0xFF)];
			int b3 = Q0[Q1[Q1[(x >>> 24) & 0xFF] ^ ((l1 >>> 24) & 0xFF)] ^ ((l0 >>> 24) & 0xFF)];
			return mds(b0, 0x01, 0x5B, 0xEF, 0xEF)
				^ mds(b1, 0xEF, 0xEF, 0x5B, 0x01)
				^ mds(b2, 0x5B, 0xEF, 0x01, 0xEF)
				^ mds(b3, 0x5B, 0x01, 0xEF, 0x5B);
		}

		private static int mds(int b, int m0, int m1, int m2, int m3) {
			return gfMult(b, m0, MDS_GF_POLY)
				| (gfMult(b, m1, MDS_GF_POLY) << 8)
				| (gfMult(b, m2, MDS_GF_POLY) << 16)
				| (gfMult(b, m3, MDS_GF_POLY) << 24);
		}

		private static int rsMdsEncode(int k0, int k1) {
			int r = 0;
			for (int word = 0; word < 2; word++) {
				r ^= (word == 0 ? k1 : k0);
				for (int j = 0; j < 4; j++) {
					int b = (r >>> 24) & 0xFF;
					int g2 = ((b << 1) ^ ((b & 0x80) != 0 ? RS_GF_POLY : 0)) & 0xFF;
					int g3 = ((b >>> 1) ^ ((b & 1) != 0 ? RS_GF_POLY >>> 1 : 0)) ^ g2;
					r = (r << 8) ^ (g3 << 24) ^ (g2 << 16) ^ (g3 << 8) ^ b;
				}
			}
			return r;
		}

		private static int gfMult(int a, int b, int poly) {
			int res = 0;
			for (int i = 0; i < 8; i++) {
				if ((b & 1) != 0)
					res ^= a;
				boolean msb = (a & 0x80) != 0;
				a = (a << 1) & 0xFF;
				if (msb)
					a ^= (poly & 0xFF);
				b >>>= 1;
			}
			return res;
		}
	}
}
