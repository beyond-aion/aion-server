package com.aionemu.gameserver.geoEngine.scene.mesh;

import java.nio.ShortBuffer;

public record IndexShortArray(short[] buf) implements IndexArray {

	public IndexShortArray(ShortBuffer buf) {
		this(new short[buf.limit()]);
		buf.get(this.buf);
	}

	@Override
	public int get(int i) {
		return buf[i] & 0xFFFF;
	}

	@Override
	public int size() {
		return buf.length;
	}

	@Override
	public void swap(int i1, int i2) {
		int p1 = i1 * 3;
		int p2 = i2 * 3;
		short t0 = buf[p1];
		short t1 = buf[p1 + 1];
		short t2 = buf[p1 + 2];
		buf[p1] = buf[p2];
		buf[p1 + 1] = buf[p2 + 1];
		buf[p1 + 2] = buf[p2 + 2];
		buf[p2] = t0;
		buf[p2 + 1] = t1;
		buf[p2 + 2] = t2;
	}
}
