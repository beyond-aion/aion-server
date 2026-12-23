package com.aionemu.gameserver.geoEngine;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferUShort;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.aionemu.gameserver.geoEngine.GeoWorldLoader.DecodedTerrain;
import com.aionemu.gameserver.geoEngine.models.GeoMap;
import com.aionemu.gameserver.geoEngine.models.Terrain;

class GeoWorldLoaderTest {

	@TempDir
	Path tempDir;

	@Test
	void loadTerrainsSharedGrayscaleAndIndexedPngs() throws IOException {
		Path geoDir = Files.createDirectory(tempDir.resolve("geo"));

		Path hmPng = geoDir.resolve("110010000,110020000_hm.png");
		Path matGrayPng = geoDir.resolve("110010000_mat.png");
		Path matIndexedPng = geoDir.resolve("110020000_mat.png");

		BufferedImage hmImg = new BufferedImage(20, 20, BufferedImage.TYPE_USHORT_GRAY);
		short[] hmData = ((DataBufferUShort) hmImg.getRaster().getDataBuffer()).getData();
		for (int x = 0; x < 20; x++)
			for (int y = 0; y < 20; y++)
				hmData[x * 20 + y] = (short) (3200 + x * 16 + y * 8);
		ImageIO.write(hmImg, "png", hmPng.toFile());

		BufferedImage matGrayImg = new BufferedImage(20, 20, BufferedImage.TYPE_BYTE_GRAY);
		byte[] matGrayData = ((DataBufferByte) matGrayImg.getRaster().getDataBuffer()).getData();
		for (int i = 0; i < matGrayData.length; i++)
			matGrayData[i] = (byte) ((i % 7) + 1);
		ImageIO.write(matGrayImg, "png", matGrayPng.toFile());

		BufferedImage matIndexedImg = new BufferedImage(20, 20, BufferedImage.TYPE_BYTE_INDEXED);
		byte[] matIndexedData = ((DataBufferByte) matIndexedImg.getRaster().getDataBuffer()).getData();
		for (int i = 0; i < matIndexedData.length; i++)
			matIndexedData[i] = (byte) ((i % 5) + 10);
		ImageIO.write(matIndexedImg, "png", matIndexedPng.toFile());

		assertNotNull(GeoWorldLoader.tryDecodeDirectPng(Files.readAllBytes(hmPng)));
		assertNotNull(GeoWorldLoader.tryDecodeDirectPng(Files.readAllBytes(matGrayPng)));
		assertNotNull(GeoWorldLoader.tryDecodeDirectPng(Files.readAllBytes(matIndexedPng)));

		GeoMap map1 = new GeoMap(110010000);
		GeoMap map2 = new GeoMap(110020000);
		GeoWorldLoader.loadTerrains(List.of(map1, map2), geoDir);

		assertTrue(map1.hasTerrain());
		assertTrue(map2.hasTerrain());
		assertTrue(map1.hasTerrainMaterials());
		assertTrue(map2.hasTerrainMaterials());
		float expectedZ = Short.toUnsignedInt(hmData[2 * 20 + 2]) * (2048f / 65536f);
		assertEquals(expectedZ, map1.getZ(4f, 4f, 500f, 0f, 1), 1e-3f);
		assertEquals(expectedZ, map2.getZ(4f, 4f, 500f, 0f, 1), 1e-3f);
		assertTrue(map1.mayHaveMaterialAt(4f, 4f, expectedZ, id -> id == (matGrayData[2 * 20 + 2] & 0xFF)));
		assertTrue(map2.mayHaveMaterialAt(4f, 4f, expectedZ, id -> id == (matIndexedData[2 * 20 + 2] & 0xFF)));
	}

	@Test
	void directPngDecoderMatchesAllFilterTypesIndexedAndMultiIdat() throws IOException {
		int w = 24, h = 25; // covers all 5 PNG filter types (0..4) across multiple rows, including row 0
		short[] heights = new short[w * h];
		byte[] materials = new byte[w * h];
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				heights[y * w + x] = (short) ((x * 731 + y * 1297 + (x ^ y) * 97) & 0xFFFF);
				materials[y * w + x] = (byte) ((x * 13 + y * 29 + 1) % 250 + 1);
			}
		}

		for (int firstRowFilter = 0; firstRowFilter <= 4; firstRowFilter++) {
			// Split IDAT across multiple chunks (including a tiny final chunk carrying only the zlib trailer)
			int idatChunkSize = firstRowFilter % 2 == 0 ? 64 : 0;
			int matColorType = firstRowFilter % 2 == 0 ? 0 : 3;
			byte[] hmPng = buildFilteredPng(w, h, 16, 0, toBigEndianBytes(heights), firstRowFilter, idatChunkSize);
			byte[] matPng = buildFilteredPng(w, h, 8, matColorType, materials, firstRowFilter, idatChunkSize);

			// Explicitly verify direct PNG decoding succeeded (did not fall back to ImageIO)
			DecodedTerrain decodedHm = GeoWorldLoader.tryDecodeDirectPng(hmPng);
			DecodedTerrain decodedMat = GeoWorldLoader.tryDecodeDirectPng(matPng);
			assertNotNull(decodedHm, "Direct decoder returned null for 16-bit heightmap filter=" + firstRowFilter);
			assertNotNull(decodedHm.heightmap());
			assertNotNull(decodedMat, "Direct decoder returned null for 8-bit materials filter=" + firstRowFilter + " colorType=" + matColorType);
			assertNotNull(decodedMat.materials());

			GeoMap directMap = new GeoMap(110010000);
			Terrain terrain = new Terrain();
			terrain.setHeightmap(decodedHm.heightmap());
			terrain.setMaterials(decodedMat.materials());
			directMap.setTerrain(terrain);

			Path hmFile = tempDir.resolve("hm_f" + firstRowFilter + ".png");
			Path matFile = tempDir.resolve("mat_f" + firstRowFilter + ".png");
			Files.write(hmFile, hmPng);
			Files.write(matFile, matPng);
			BufferedImage refHm = ImageIO.read(hmFile.toFile());
			BufferedImage refMat = ImageIO.read(matFile.toFile());
			assertArrayEquals(heights, ((DataBufferUShort) refHm.getRaster().getDataBuffer()).getData());
			assertArrayEquals(materials, ((DataBufferByte) refMat.getRaster().getDataBuffer()).getData());

			for (int x = 1; x < w - 1; x++) {
				for (int y = 1; y < h - 1; y++) {
					short raw = heights[x * h + y];
					if ((raw & 1) != 0) {
						assertTrue(Float.isNaN(directMap.getZ(x * 2f, y * 2f, 2048f, -1f, 1)));
						continue;
					}
					float expectedZ = (Short.toUnsignedInt(raw) & ~1) * (2048f / 65536f);
					assertEquals(expectedZ, directMap.getZ(x * 2f, y * 2f, 2048f, -1f, 1), 1e-3f);
					int expectedMat = materials[x * h + y] & 0xFF;
					assertTrue(directMap.mayHaveMaterialAt(x * 2f, y * 2f, expectedZ, id -> id == expectedMat));
				}
			}
		}
	}

	@Test
	void directPngDecoderRejectsCorruptCrcTrailerAndMissingIend() throws IOException {
		byte[] pixels = new byte[16 * 16];
		for (int i = 0; i < pixels.length; i++)
			pixels[i] = (byte) (i & 0xFF);
		byte[] validPng = buildFilteredPng(16, 16, 8, 0, pixels, 0, 0);
		assertNotNull(GeoWorldLoader.tryDecodeDirectPng(validPng));

		// 1. Corrupt IHDR CRC
		byte[] badIhdrCrc = validPng.clone();
		badIhdrCrc[32] ^= 1;
		assertNull(GeoWorldLoader.tryDecodeDirectPng(badIhdrCrc));

		// 2. Corrupt IDAT CRC
		byte[] badIdatCrc = validPng.clone();
		int idatLen = readIntBE(badIdatCrc, 33);
		badIdatCrc[33 + 8 + idatLen] ^= 1;
		assertNull(GeoWorldLoader.tryDecodeDirectPng(badIdatCrc));

		// 3. Corrupt zlib Adler-32 trailer with a recomputed valid IDAT CRC
		byte[] badZlibTrailer = validPng.clone();
		badZlibTrailer[33 + 8 + idatLen - 1] ^= 1;
		recomputeChunkCrc(badZlibTrailer, 33);
		assertNull(GeoWorldLoader.tryDecodeDirectPng(badZlibTrailer));

		// 4. Truncated zlib trailer (last 2 bytes removed, valid IDAT CRC + valid IEND)
		byte[] compressed = Arrays.copyOfRange(validPng, 33 + 8, 33 + 8 + idatLen);
		byte[] truncatedCompressed = Arrays.copyOf(compressed, compressed.length - 2);
		ByteArrayOutputStream truncPng = new ByteArrayOutputStream();
		DataOutputStream out = new DataOutputStream(truncPng);
		out.write(validPng, 0, 33);
		writeChunk(out, "IDAT", truncatedCompressed);
		writeChunk(out, "IEND", new byte[0]);
		assertNull(GeoWorldLoader.tryDecodeDirectPng(truncPng.toByteArray()));

		// 5. Missing IEND chunk
		byte[] missingIend = Arrays.copyOf(validPng, validPng.length - 12);
		assertNull(GeoWorldLoader.tryDecodeDirectPng(missingIend));

		// 6. Trailing bytes inside the final IDAT chunk after the zlib stream
		byte[] trailingInIdat = Arrays.copyOf(compressed, compressed.length + 2);
		ByteArrayOutputStream trailingPng = new ByteArrayOutputStream();
		DataOutputStream trailingOut = new DataOutputStream(trailingPng);
		trailingOut.write(validPng, 0, 33);
		writeChunk(trailingOut, "IDAT", trailingInIdat);
		writeChunk(trailingOut, "IEND", new byte[0]);
		assertNull(GeoWorldLoader.tryDecodeDirectPng(trailingPng.toByteArray()));
	}

	private static byte[] toBigEndianBytes(short[] shorts) {
		byte[] out = new byte[shorts.length * 2];
		for (int i = 0; i < shorts.length; i++) {
			out[i * 2] = (byte) (shorts[i] >>> 8);
			out[i * 2 + 1] = (byte) shorts[i];
		}
		return out;
	}

	private static byte[] buildFilteredPng(int w, int h, int bitDepth, int colorType, byte[] pixels, int firstRowFilter, int maxIdatChunkSize) throws IOException {
		int bpp = bitDepth >> 3;
		int stride = w * bpp;
		ByteArrayOutputStream raw = new ByteArrayOutputStream(h * (stride + 1));
		for (int row = 0; row < h; row++) {
			int filter = row == 0 ? firstRowFilter : (row + firstRowFilter) % 5;
			raw.write(filter);
			int rowStart = row * stride;
			int prevStart = (row - 1) * stride;
			for (int i = 0; i < stride; i++) {
				int x = pixels[rowStart + i] & 0xFF;
				int a = i >= bpp ? pixels[rowStart + i - bpp] & 0xFF : 0;
				int b = row > 0 ? pixels[prevStart + i] & 0xFF : 0;
				int c = row > 0 && i >= bpp ? pixels[prevStart + i - bpp] & 0xFF : 0;
				int pred = switch (filter) {
					case 0 -> 0;
					case 1 -> a;
					case 2 -> b;
					case 3 -> (a + b) >>> 1;
					case 4 -> {
						int p = a + b - c;
						int pa = Math.abs(p - a);
						int pb = Math.abs(p - b);
						int pc = Math.abs(p - c);
						yield pa <= pb && pa <= pc ? a : pb <= pc ? b : c;
					}
					default -> throw new IllegalArgumentException();
				};
				raw.write((x - pred) & 0xFF);
			}
		}
		ByteArrayOutputStream compressedBuf = new ByteArrayOutputStream();
		try (DeflaterOutputStream dos = new DeflaterOutputStream(compressedBuf)) {
			dos.write(raw.toByteArray());
		}
		byte[] compressed = compressedBuf.toByteArray();

		ByteArrayOutputStream png = new ByteArrayOutputStream();
		DataOutputStream out = new DataOutputStream(png);
		out.write(new byte[] { (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n' });
		ByteArrayOutputStream ihdr = new ByteArrayOutputStream(13);
		DataOutputStream ihdrOut = new DataOutputStream(ihdr);
		ihdrOut.writeInt(w);
		ihdrOut.writeInt(h);
		ihdrOut.writeByte(bitDepth);
		ihdrOut.writeByte(colorType);
		ihdrOut.writeByte(0);
		ihdrOut.writeByte(0);
		ihdrOut.writeByte(0);
		writeChunk(out, "IHDR", ihdr.toByteArray());
		if (colorType == 3) {
			byte[] palette = new byte[256 * 3];
			for (int i = 0; i < 256; i++)
				palette[i * 3] = palette[i * 3 + 1] = palette[i * 3 + 2] = (byte) i;
			writeChunk(out, "PLTE", palette);
		}
		if (maxIdatChunkSize > 0 && compressed.length > 2) {
			// Leave the last 2 bytes (part of the Adler-32 trailer) in their own final IDAT chunk
			int bodyEnd = compressed.length - 2;
			for (int off = 0; off < bodyEnd; off += maxIdatChunkSize)
				writeChunk(out, "IDAT", Arrays.copyOfRange(compressed, off, Math.min(off + maxIdatChunkSize, bodyEnd)));
			writeChunk(out, "IDAT", Arrays.copyOfRange(compressed, bodyEnd, compressed.length));
		} else {
			writeChunk(out, "IDAT", compressed);
		}
		writeChunk(out, "IEND", new byte[0]);
		return png.toByteArray();
	}

	private static void writeChunk(DataOutputStream out, String type, byte[] data) throws IOException {
		out.writeInt(data.length);
		byte[] typeBytes = type.getBytes();
		out.write(typeBytes);
		out.write(data);
		CRC32 crc = new CRC32();
		crc.update(typeBytes);
		crc.update(data);
		out.writeInt((int) crc.getValue());
	}

	private static void recomputeChunkCrc(byte[] png, int chunkPos) {
		int len = readIntBE(png, chunkPos);
		CRC32 crc = new CRC32();
		crc.update(png, chunkPos + 4, 4 + len);
		int val = (int) crc.getValue();
		int crcPos = chunkPos + 8 + len;
		png[crcPos] = (byte) (val >>> 24);
		png[crcPos + 1] = (byte) (val >>> 16);
		png[crcPos + 2] = (byte) (val >>> 8);
		png[crcPos + 3] = (byte) val;
	}

	private static int readIntBE(byte[] b, int o) {
		return ((b[o] & 0xFF) << 24) | ((b[o + 1] & 0xFF) << 16) | ((b[o + 2] & 0xFF) << 8) | (b[o + 3] & 0xFF);
	}
}
