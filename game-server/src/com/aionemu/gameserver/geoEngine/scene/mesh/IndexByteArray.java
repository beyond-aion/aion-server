package com.aionemu.gameserver.geoEngine.scene.mesh;

import java.nio.ByteBuffer;

public record IndexByteArray(byte[] buf) implements IndexArray {

	public IndexByteArray(ByteBuffer buf) {
		this(new byte[buf.limit()]);
		buf.get(this.buf);
	}

	@Override
	public int get(int i) {
		return buf[i] & 0xFF;
	}

	@Override
	public int size() {
		return buf.length;
	}

	@Override
	public void swap(int i1, int i2) {
		int p1 = i1 * 3;
		int p2 = i2 * 3;
		byte t0 = buf[p1];
		byte t1 = buf[p1 + 1];
		byte t2 = buf[p1 + 2];
		buf[p1] = buf[p2];
		buf[p1 + 1] = buf[p2 + 1];
		buf[p1 + 2] = buf[p2 + 2];
		buf[p2] = t0;
		buf[p2 + 1] = t1;
		buf[p2 + 2] = t2;
	}
}
