/*
 * Copyright (c) 2009-2010 jMonkeyEngine
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are
 * met:
 *
 * * Redistributions of source code must retain the above copyright
 *   notice, this list of conditions and the following disclaimer.
 *
 * * Redistributions in binary form must reproduce the above copyright
 *   notice, this list of conditions and the following disclaimer in the
 *   documentation and/or other materials provided with the distribution.
 *
 * * Neither the name of 'jMonkeyEngine' nor the names of its contributors
 *   may be used to endorse or promote products derived from this software
 *   without specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
 * "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED
 * TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR
 * PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR
 * CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL,
 * EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO,
 * PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR
 * PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF
 * LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING
 * NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 * SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */

package com.aionemu.gameserver.geoEngine.collision;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;

public class CollisionResults implements Iterable<CollisionResult> {

	private ArrayList<CollisionResult> results;
	private CollisionResult closest;
	private boolean sorted = true;
	private final byte intentions;
	private final int instanceId;
	private final boolean onlyFirst;
	private final boolean closestOnly;
	private final IgnoreProperties ignoreProperties;
	private boolean invalidateSlopingSurface;
	private boolean ignoreSlopingSurface;
	private boolean collectSurfaceNormals;

	public CollisionResults(byte intentions, int instanceId, IgnoreProperties ignoreProperties) {
		this(intentions, instanceId, false, false, ignoreProperties);
	}

	public CollisionResults(byte intentions, int instanceId) {
		this(intentions, instanceId, false, false, null);
	}

	public CollisionResults(byte intentions, int instanceId, boolean searchFirst) {
		this(intentions, instanceId, searchFirst, false, null);
	}

	public CollisionResults(byte intentions, int instanceId, boolean searchFirst, IgnoreProperties ignoreProperties) {
		this(intentions, instanceId, searchFirst, false, ignoreProperties);
	}

	private CollisionResults(byte intentions, int instanceId, boolean searchFirst, boolean closestOnly, IgnoreProperties ignoreProperties) {
		this.intentions = intentions;
		this.instanceId = instanceId;
		this.onlyFirst = searchFirst;
		this.closestOnly = closestOnly;
		this.ignoreProperties = ignoreProperties;
	}

	public static CollisionResults closest(byte intentions, int instanceId) {
		return closest(intentions, instanceId, null);
	}

	public static CollisionResults closest(byte intentions, int instanceId, IgnoreProperties ignoreProperties) {
		return new CollisionResults(intentions, instanceId, false, true, ignoreProperties);
	}

	public void clear() {
		closest = null;
		if (results != null)
			results.clear();
		sorted = true;
	}

	private void sortIfNeeded() {
		if (!sorted) {
			results.sort(null);
			sorted = true;
		}
	}

	@Override
	public Iterator<CollisionResult> iterator() {
		if (closestOnly || onlyFirst)
			return closest == null ? Collections.emptyIterator() : Collections.singleton(closest).iterator();
		if (results == null || results.isEmpty())
			return Collections.emptyIterator();
		sortIfNeeded();
		return results.iterator();
	}

	public void addCollision(CollisionResult result) {
		if (Float.isNaN(result.getDistance()))
			return;
		if (closestOnly || onlyFirst) {
			if (closest == null || (closestOnly && result.getDistance() < closest.getDistance()))
				closest = result;
			return;
		}
		if (results == null)
			results = new ArrayList<>();
		results.add(result);
		sorted = false;
	}

	public int size() {
		if (closestOnly || onlyFirst)
			return closest == null ? 0 : 1;
		return results == null ? 0 : results.size();
	}

	public CollisionResult getClosestCollision() {
		if (closestOnly || onlyFirst)
			return closest;
		if (results == null || results.isEmpty())
			return null;
		sortIfNeeded();
		return results.get(0);
	}

	public CollisionResult getFarthestCollision() {
		if (closestOnly || onlyFirst)
			return closest;
		if (results == null || results.isEmpty())
			return null;
		sortIfNeeded();
		return results.get(results.size() - 1);
	}

	public CollisionResult getCollision(int index) {
		if (closestOnly || onlyFirst) {
			if (index == 0 && closest != null)
				return closest;
			throw new IndexOutOfBoundsException(index);
		}
		if (results == null)
			throw new IndexOutOfBoundsException(index);
		sortIfNeeded();
		return results.get(index);
	}

	@Override
	public String toString() {
		StringBuilder sb = new StringBuilder();
		sb.append("CollisionResults[");
		if (closestOnly || onlyFirst) {
			if (closest != null)
				sb.append(closest);
		} else if (results != null) {
			for (CollisionResult result : results)
				sb.append(result).append(", ");
			if (!results.isEmpty())
				sb.setLength(sb.length() - 2);
		}
		sb.append("]");
		return sb.toString();
	}

	/**
	 * @return True if the results should only contain one collision max.
	 */
	public boolean isOnlyFirst() {
		return onlyFirst;
	}

	/**
	 * @return True if only the closest collision needs to be kept and ray limits may be tightened as hits are found.
	 */
	public boolean isClosestOnly() {
		return closestOnly;
	}

	public byte getIntentions() {
		return intentions;
	}

	public int getInstanceId() {
		return instanceId;
	}

	public IgnoreProperties getIgnoreProperties() {
		return this.ignoreProperties;
	}

	public boolean shouldInvalidateSlopingSurface() {
		return invalidateSlopingSurface;
	}

	public void setInvalidateSlopingSurface(boolean invalidateSlopingSurface) {
		this.invalidateSlopingSurface = invalidateSlopingSurface;
	}

	/**
	 * @return True if surfaces which are too steep to stand on should not be hit at all, so the ray goes on to the next surface.
	 */
	public boolean shouldIgnoreSlopingSurface() {
		return ignoreSlopingSurface;
	}

	public void setIgnoreSlopingSurface(boolean ignoreSlopingSurface) {
		this.ignoreSlopingSurface = ignoreSlopingSurface;
	}

	/**
	 * @return True if each collision should carry the normal of the surface that was hit, which costs a few allocations per hit.
	 */
	public boolean shouldCollectSurfaceNormals() {
		return collectSurfaceNormals;
	}

	public void setCollectSurfaceNormals(boolean collectSurfaceNormals) {
		this.collectSurfaceNormals = collectSurfaceNormals;
	}
}
