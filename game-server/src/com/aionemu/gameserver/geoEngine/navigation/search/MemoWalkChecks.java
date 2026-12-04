package com.aionemu.gameserver.geoEngine.navigation.search;

import java.util.Arrays;

/**
 * Remembers the last direct walk and the last walk stop of one search owner, so that a second search for the same two points does not
 * run the same movement check again. The footprint pass of a search does not change the walk: {@link PathSearch} asks for the direct
 * walk and the walk stop with the same points in each pass, whatever the footprint.
 *
 * <p>An instance must live for one call only (the navigator creates one per moveToGoal call). Doors and creatures can change between
 * calls, so the memory is never kept longer than that.
 */
public final class MemoWalkChecks implements WalkChecks {

	private final WalkChecks delegate;
	private float[] directFrom, directTo;
	private boolean directResult;
	private float[] stopFrom, stopTo;
	private WalkStop stopResult;

	public MemoWalkChecks(WalkChecks delegate) {
		this.delegate = delegate;
	}

	@Override
	public boolean directWalk(float[] from, float[] to) {
		if (!Arrays.equals(from, directFrom) || !Arrays.equals(to, directTo)) {
			directResult = delegate.directWalk(from, to);
			directFrom = from.clone();
			directTo = to.clone();
		}
		return directResult;
	}

	@Override
	public WalkStop walkStop(float[] from, float[] to) {
		if (!Arrays.equals(from, stopFrom) || !Arrays.equals(to, stopTo)) {
			stopResult = delegate.walkStop(from, to);
			stopFrom = from.clone();
			stopTo = to.clone();
		}
		return stopResult;
	}

	@Override
	public boolean usesLinkWalk() {
		return delegate.usesLinkWalk();
	}
}
