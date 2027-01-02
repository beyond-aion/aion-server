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

package com.aionemu.gameserver.geoEngine.collision.bih;

import static java.lang.Math.*;

import java.util.Arrays;

import com.aionemu.gameserver.geoEngine.bounding.BoundingBox;
import com.aionemu.gameserver.geoEngine.collision.CollisionResult;
import com.aionemu.gameserver.geoEngine.collision.CollisionResults;
import com.aionemu.gameserver.geoEngine.math.Ray;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.geoEngine.scene.Geometry;
import com.aionemu.gameserver.geoEngine.scene.Mesh;

public class BIHTree {

	public static final int MAX_TREE_DEPTH = 100;
	public static final int MAX_TRIS_PER_NODE = 8;
	public static final int MIN_TRIS_FOR_TREE = 16;
	private static final int INTERNAL_STRIDE = 2;
	private static final int LEAF_AXIS = 3;
	private static final int LEAF_SENTINEL = 0x3FFF;
	private static final int SAH_BINS = 12;
	private static final float QUANT_MAX = 65535f;
	private static final float PLANE_EPS = 0.0001f;
	private static final ThreadLocal<TraversalScratch> SCRATCH = ThreadLocal.withInitial(TraversalScratch::new);

	private static final class TraversalScratch {

		final Vector3f localOrigin = new Vector3f();
		final Vector3f localDirection = new Vector3f();
		final Ray localRay = new Ray(localOrigin, localDirection);
		final Vector3f v1 = new Vector3f();
		final Vector3f v2 = new Vector3f();
		final Vector3f v3 = new Vector3f();
		final int[] stackNodes = new int[MAX_TREE_DEPTH + 1];
		final float[] stackMin = new float[MAX_TREE_DEPTH + 1];
		final float[] stackMax = new float[MAX_TREE_DEPTH + 1];
		final float[] origins = new float[3];
		final float[] invDirections = new float[3];
	}

	/**
	 * Flat DFS-preorder representation of the BIH tree:
	 * - Internal node (2 ints): [0] = (rightChildOffset << 2) | axis (0..2), [1] = (leftPlaneQ << 16) | rightPlaneQ; left child is at offset + 2.
	 *   Planes are conservatively quantized to [0..65535] relative to the padded mesh AABB (left rounded up, right rounded down).
	 * - Compact leaf node (1 int): [0] = ((rightIndex - leftIndex) << 18) | (leftIndex << 2) | 3 (when leftIndex <= 65535 and count <= 16383).
	 * - Extended leaf node (3 ints): [0] = (0x3FFF << 18) | 3, [1] = leftIndex, [2] = rightIndex.
	 */
	private final int[] nodes;
	private final Mesh mesh;
	private final float minX, minY, minZ;
	private final float scaleX, scaleY, scaleZ;

	private BIHTree(Mesh mesh, int[] nodes, float minX, float minY, float minZ, float scaleX, float scaleY, float scaleZ) {
		this.mesh = mesh;
		this.nodes = nodes;
		this.minX = minX;
		this.minY = minY;
		this.minZ = minZ;
		this.scaleX = scaleX;
		this.scaleY = scaleY;
		this.scaleZ = scaleZ;
	}

	public static BIHTree construct(Mesh mesh) {
		int numTris = mesh.getTriangleCount();
		if (numTris == 0)
			return new BIHTree(mesh, new int[0], 0f, 0f, 0f, 0f, 0f, 0f);
		NodeBuilder builder = new NodeBuilder(max(INTERNAL_STRIDE, (numTris * 3) / 5));
		Vector3f v1 = new Vector3f(), v2 = new Vector3f(), v3 = new Vector3f();
		Vector3f min = new Vector3f(), max = new Vector3f();
		float bxMin, byMin, bzMin, bxMax, byMax, bzMax;
		if (mesh.getBound() instanceof BoundingBox b) {
			float cx = b.getCenterX(), cy = b.getCenterY(), cz = b.getCenterZ();
			bxMin = cx - b.getXExtent();
			byMin = cy - b.getYExtent();
			bzMin = cz - b.getZExtent();
			bxMax = cx + b.getXExtent();
			byMax = cy + b.getYExtent();
			bzMax = cz + b.getZExtent();
		} else {
			computeBounds(mesh, 0, numTris - 1, min, max, v1, v2, v3);
			bxMin = min.x;
			byMin = min.y;
			bzMin = min.z;
			bxMax = max.x;
			byMax = max.y;
			bzMax = max.z;
		}
		float qMinX = padDown(bxMin), qMaxX = padUp(bxMax);
		float qMinY = padDown(byMin), qMaxY = padUp(byMax);
		float qMinZ = padDown(bzMin), qMaxZ = padUp(bzMax);
		float scaleX = (qMaxX - qMinX) > 1e-6f ? QUANT_MAX / (qMaxX - qMinX) : QUANT_MAX;
		float scaleY = (qMaxY - qMinY) > 1e-6f ? QUANT_MAX / (qMaxY - qMinY) : QUANT_MAX;
		float scaleZ = (qMaxZ - qMinZ) > 1e-6f ? QUANT_MAX / (qMaxZ - qMinZ) : QUANT_MAX;
		SahScratch sah = new SahScratch(qMinX, qMinY, qMinZ, scaleX, scaleY, scaleZ);
		createNode(mesh, 0, numTris - 1, 0, builder, v1, v2, v3, min, max, sah);
		return new BIHTree(mesh, builder.toArray(), qMinX, qMinY, qMinZ, scaleX, scaleY, scaleZ);
	}

	private static final class SahScratch {

		final float minX, minY, minZ;
		final float scaleX, scaleY, scaleZ;
		final int[] count = new int[SAH_BINS];
		final float[] bMinX = new float[SAH_BINS], bMinY = new float[SAH_BINS], bMinZ = new float[SAH_BINS];
		final float[] bMaxX = new float[SAH_BINS], bMaxY = new float[SAH_BINS], bMaxZ = new float[SAH_BINS];
		final int[] leftCount = new int[SAH_BINS - 1];
		final float[] leftArea = new float[SAH_BINS - 1];
		float bestSplit;

		SahScratch(float minX, float minY, float minZ, float scaleX, float scaleY, float scaleZ) {
			this.minX = minX;
			this.minY = minY;
			this.minZ = minZ;
			this.scaleX = scaleX;
			this.scaleY = scaleY;
			this.scaleZ = scaleZ;
		}
	}

	private static float surfaceArea(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
		float dx = maxX - minX;
		float dy = maxY - minY;
		float dz = maxZ - minZ;
		return dx * dy + dy * dz + dz * dx;
	}

	private static int findBestSahSplit(Mesh mesh, int l, int r, Vector3f v1, Vector3f v2, Vector3f v3, SahScratch sah) {
		float cMinX = Float.POSITIVE_INFINITY, cMinY = Float.POSITIVE_INFINITY, cMinZ = Float.POSITIVE_INFINITY;
		float cMaxX = Float.NEGATIVE_INFINITY, cMaxY = Float.NEGATIVE_INFINITY, cMaxZ = Float.NEGATIVE_INFINITY;
		for (int i = l; i <= r; i++) {
			mesh.getTriangle(i, v1, v2, v3);
			float cx = v1.x + v2.x + v3.x;
			float cy = v1.y + v2.y + v3.y;
			float cz = v1.z + v2.z + v3.z;
			if (cx < cMinX)
				cMinX = cx;
			if (cy < cMinY)
				cMinY = cy;
			if (cz < cMinZ)
				cMinZ = cz;
			if (cx > cMaxX)
				cMaxX = cx;
			if (cy > cMaxY)
				cMaxY = cy;
			if (cz > cMaxZ)
				cMaxZ = cz;
		}
		int[] count = sah.count;
		float[] bMinX = sah.bMinX, bMinY = sah.bMinY, bMinZ = sah.bMinZ;
		float[] bMaxX = sah.bMaxX, bMaxY = sah.bMaxY, bMaxZ = sah.bMaxZ;
		int[] leftCount = sah.leftCount;
		float[] leftArea = sah.leftArea;

		float bestCost = Float.POSITIVE_INFINITY;
		int bestAxis = -1;
		float bestSplit = 0f;

		for (int axis = 0; axis < 3; axis++) {
			float cMin = axis == 0 ? cMinX : axis == 1 ? cMinY : cMinZ;
			float cMax = axis == 0 ? cMaxX : axis == 1 ? cMaxY : cMaxZ;
			float extent = cMax - cMin;
			if (!(extent > 3e-6f))
				continue;
			float scale = SAH_BINS / extent;
			Arrays.fill(count, 0);
			for (int b = 0; b < SAH_BINS; b++) {
				bMinX[b] = bMinY[b] = bMinZ[b] = Float.POSITIVE_INFINITY;
				bMaxX[b] = bMaxY[b] = bMaxZ[b] = Float.NEGATIVE_INFINITY;
			}
			for (int i = l; i <= r; i++) {
				mesh.getTriangle(i, v1, v2, v3);
				float c = v1.get(axis) + v2.get(axis) + v3.get(axis);
				int b = clamp((int) ((c - cMin) * scale), 0, SAH_BINS - 1);
				count[b]++;
				float tMinX = min(v1.x, min(v2.x, v3.x)), tMaxX = max(v1.x, max(v2.x, v3.x));
				float tMinY = min(v1.y, min(v2.y, v3.y)), tMaxY = max(v1.y, max(v2.y, v3.y));
				float tMinZ = min(v1.z, min(v2.z, v3.z)), tMaxZ = max(v1.z, max(v2.z, v3.z));
				if (tMinX < bMinX[b])
					bMinX[b] = tMinX;
				if (tMinY < bMinY[b])
					bMinY[b] = tMinY;
				if (tMinZ < bMinZ[b])
					bMinZ[b] = tMinZ;
				if (tMaxX > bMaxX[b])
					bMaxX[b] = tMaxX;
				if (tMaxY > bMaxY[b])
					bMaxY[b] = tMaxY;
				if (tMaxZ > bMaxZ[b])
					bMaxZ[b] = tMaxZ;
			}
			float curMinX = Float.POSITIVE_INFINITY, curMinY = Float.POSITIVE_INFINITY, curMinZ = Float.POSITIVE_INFINITY;
			float curMaxX = Float.NEGATIVE_INFINITY, curMaxY = Float.NEGATIVE_INFINITY, curMaxZ = Float.NEGATIVE_INFINITY;
			int curCount = 0;
			for (int b = 0; b < SAH_BINS - 1; b++) {
				if (count[b] > 0) {
					curCount += count[b];
					if (bMinX[b] < curMinX)
						curMinX = bMinX[b];
					if (bMinY[b] < curMinY)
						curMinY = bMinY[b];
					if (bMinZ[b] < curMinZ)
						curMinZ = bMinZ[b];
					if (bMaxX[b] > curMaxX)
						curMaxX = bMaxX[b];
					if (bMaxY[b] > curMaxY)
						curMaxY = bMaxY[b];
					if (bMaxZ[b] > curMaxZ)
						curMaxZ = bMaxZ[b];
				}
				leftCount[b] = curCount;
				leftArea[b] = curCount > 0 ? surfaceArea(curMinX, curMinY, curMinZ, curMaxX, curMaxY, curMaxZ) : 0f;
			}
			curMinX = curMinY = curMinZ = Float.POSITIVE_INFINITY;
			curMaxX = curMaxY = curMaxZ = Float.NEGATIVE_INFINITY;
			curCount = 0;
			for (int b = SAH_BINS - 1; b >= 1; b--) {
				if (count[b] > 0) {
					curCount += count[b];
					if (bMinX[b] < curMinX)
						curMinX = bMinX[b];
					if (bMinY[b] < curMinY)
						curMinY = bMinY[b];
					if (bMinZ[b] < curMinZ)
						curMinZ = bMinZ[b];
					if (bMaxX[b] > curMaxX)
						curMaxX = bMaxX[b];
					if (bMaxY[b] > curMaxY)
						curMaxY = bMaxY[b];
					if (bMaxZ[b] > curMaxZ)
						curMaxZ = bMaxZ[b];
				}
				int lc = leftCount[b - 1];
				if (lc > 0 && curCount > 0) {
					float rightArea = surfaceArea(curMinX, curMinY, curMinZ, curMaxX, curMaxY, curMaxZ);
					float cost = lc * leftArea[b - 1] + curCount * rightArea;
					if (cost < bestCost) {
						bestCost = cost;
						bestAxis = axis;
						bestSplit = (cMin + b * (extent / SAH_BINS)) * (1f / 3f);
					}
				}
			}
		}
		sah.bestSplit = bestSplit;
		return bestAxis;
	}

	private static final class NodeBuilder {

		int[] data;
		int size;

		NodeBuilder(int initialCapacity) {
			data = new int[initialCapacity];
		}

		int alloc(int ints) {
			int offset = size;
			int nextSize = offset + ints;
			if (nextSize > data.length)
				data = Arrays.copyOf(data, max(nextSize, data.length + (data.length >> 1)));
			size = nextSize;
			return offset;
		}

		int[] toArray() {
			return size == data.length ? data : Arrays.copyOf(data, size);
		}
	}

	private static int sortTriangles(Mesh mesh, int l, int r, float split, int axis, Vector3f v1, Vector3f v2, Vector3f v3) {
		int pivot = l;
		int j = r;

		while (pivot <= j) {
			mesh.getTriangle(pivot, v1, v2, v3);
			if ((v1.get(axis) + v2.get(axis) + v3.get(axis)) * (1f / 3f) > split) {
				mesh.swapTriangles(pivot, j);
				--j;
			} else {
				++pivot;
			}
		}

		return pivot;
	}

	private static void computeBounds(Mesh mesh, int l, int r, Vector3f min, Vector3f max, Vector3f v1, Vector3f v2, Vector3f v3) {
		min.set(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY);
		max.set(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY);
		for (int i = l; i <= r; i++) {
			mesh.getTriangle(i, v1, v2, v3);
			BoundingBox.checkMinMax(min, max, v1);
			BoundingBox.checkMinMax(min, max, v2);
			BoundingBox.checkMinMax(min, max, v3);
		}
	}

	private static int quantizeUp(float value, int axis, SahScratch sah) {
		double origin = axis == 0 ? sah.minX : axis == 1 ? sah.minY : sah.minZ;
		double scale = axis == 0 ? sah.scaleX : axis == 1 ? sah.scaleY : sah.scaleZ;
		int q = (int) ceil((padUp(value) - origin) * scale);
		return clamp(q, 0, 65535);
	}

	private static int quantizeDown(float value, int axis, SahScratch sah) {
		double origin = axis == 0 ? sah.minX : axis == 1 ? sah.minY : sah.minZ;
		double scale = axis == 0 ? sah.scaleX : axis == 1 ? sah.scaleY : sah.scaleZ;
		int q = (int) floor((padDown(value) - origin) * scale);
		return clamp(q, 0, 65535);
	}

	private static void createNode(Mesh mesh, int l, int r, int depth, NodeBuilder builder, Vector3f v1, Vector3f v2, Vector3f v3, Vector3f min, Vector3f max,
		SahScratch sah) {
		if ((r - l) < MAX_TRIS_PER_NODE || depth > MAX_TREE_DEPTH) {
			int countMinus1 = r - l;
			if (l <= 0xFFFF && countMinus1 < LEAF_SENTINEL) {
				int offset = builder.alloc(1);
				builder.data[offset] = (countMinus1 << 18) | (l << 2) | LEAF_AXIS;
			} else {
				int offset = builder.alloc(3);
				builder.data[offset] = (LEAF_SENTINEL << 18) | LEAF_AXIS;
				builder.data[offset + 1] = l;
				builder.data[offset + 2] = r;
			}
			return;
		}

		int axis = findBestSahSplit(mesh, l, r, v1, v2, v3, sah);
		int pivot;
		if (axis >= 0) {
			pivot = sortTriangles(mesh, l, r, sah.bestSplit, axis, v1, v2, v3);
			if (pivot <= l || pivot > r)
				pivot = (l + r + 1) >>> 1;
		} else {
			axis = 0;
			pivot = (l + r + 1) >>> 1;
		}

		int offset = builder.alloc(INTERNAL_STRIDE);

		// Left child (immediately follows at offset + INTERNAL_STRIDE)
		computeBounds(mesh, l, pivot - 1, min, max, v1, v2, v3);
		int leftQ = quantizeUp(max.get(axis), axis, sah);
		createNode(mesh, l, pivot - 1, depth + 1, builder, v1, v2, v3, min, max, sah);

		// Right child
		int rightOffset = builder.size;
		builder.data[offset] = (rightOffset << 2) | axis;
		computeBounds(mesh, pivot, r, min, max, v1, v2, v3);
		int rightQ = quantizeDown(min.get(axis), axis, sah);
		builder.data[offset + 1] = (leftQ << 16) | rightQ;
		createNode(mesh, pivot, r, depth + 1, builder, v1, v2, v3, min, max, sah);
	}

	public static int collideLeaf(Mesh mesh, Ray ray, Geometry geometry, CollisionResults results) {
		int numTris = mesh.getTriangleCount();
		if (numTris == 0)
			return 0;
		TraversalScratch scratch = SCRATCH.get();
		return intersectTriangles(mesh, ray, ray, ray.direction.length(), geometry, 0, numTris - 1, scratch.v1, scratch.v2, scratch.v3, results, false);
	}

	public int collideWith(Ray r, Geometry geometry, float sceneMin, float sceneMax, CollisionResults results) {
		int[] nodes = this.nodes;
		if (nodes.length == 0 || !(sceneMin <= sceneMax) || sceneMax < 0f || sceneMin == Float.POSITIVE_INFINITY || !(r.limit >= 0f))
			return 0;
		float dirLen = r.direction.length();
		if (!(dirLen > 0f) || !Float.isFinite(dirLen))
			return 0;
		TraversalScratch scratch = SCRATCH.get();
		int[] stackNodes = scratch.stackNodes;
		float[] stackMin = scratch.stackMin;
		float[] stackMax = scratch.stackMax;

		Vector3f localOrigin = scratch.localOrigin;
		Vector3f localDirection = scratch.localDirection;
		geometry.worldToLocalRay(r, localOrigin, localDirection);
		if (!Float.isFinite(localOrigin.x) || !Float.isFinite(localOrigin.y) || !Float.isFinite(localOrigin.z)
			|| !Float.isFinite(localDirection.x) || !Float.isFinite(localDirection.y) || !Float.isFinite(localDirection.z))
			return 0;

		float[] origins = scratch.origins;
		origins[0] = (localOrigin.x - minX) * scaleX;
		origins[1] = (localOrigin.y - minY) * scaleY;
		origins[2] = (localOrigin.z - minZ) * scaleZ;
		float[] invDirections = scratch.invDirections;
		float scaledX = localDirection.x * scaleX;
		invDirections[0] = abs(scaledX) >= 1e-12f ? 1f / scaledX : 0f;
		float scaledY = localDirection.y * scaleY;
		invDirections[1] = abs(scaledY) >= 1e-12f ? 1f / scaledY : 0f;
		float scaledZ = localDirection.z * scaleZ;
		invDirections[2] = abs(scaledZ) >= 1e-12f ? 1f / scaledZ : 0f;

		Vector3f v1 = scratch.v1, v2 = scratch.v2, v3 = scratch.v3;
		int cols = 0;

		float tLimit = r.limit < Float.POSITIVE_INFINITY ? padUp(r.limit / dirLen) : Float.POSITIVE_INFINITY;
		stackNodes[0] = 0;
		stackMin[0] = max(0f, padDown(sceneMin));
		stackMax[0] = min(sceneMax < Float.POSITIVE_INFINITY ? padUp(sceneMax) : sceneMax, tLimit);
		int sp = 1;
		stackloop:
		while (sp > 0) {
			sp--;
			int node = stackNodes[sp];
			float tMin = stackMin[sp];
			float tMax = min(stackMax[sp], tLimit);

			if (tMax < tMin)
				continue;

			int header = nodes[node];
			int a = header & 3;
			while (a != LEAF_AXIS) {
				// find the origin and direction value for the given axis
				float origin = origins[a];
				float invDirection = invDirections[a];
				int planes = nodes[node + 1];
				float leftPlane = planes >>> 16;
				float rightPlane = planes & 0xFFFF;
				int nearNode = node + INTERNAL_STRIDE;
				int farNode = header >>> 2;

				if (invDirection == 0f) {
					boolean hitLeft = origin <= leftPlane;
					boolean hitRight = origin >= rightPlane;
					if (!hitLeft && !hitRight)
						continue stackloop;
					if (hitLeft && hitRight) {
						stackNodes[sp] = farNode;
						stackMin[sp] = tMin;
						stackMax[sp] = tMax;
						sp++;
						node = nearNode;
					} else {
						node = hitLeft ? nearNode : farNode;
					}
					header = nodes[node];
					a = header & 3;
					continue;
				}

				float tNearSplit = (leftPlane - origin) * invDirection;
				float tFarSplit = (rightPlane - origin) * invDirection;

				if (invDirection < 0) {
					float tmpSplit = tNearSplit;
					tNearSplit = tFarSplit;
					tFarSplit = tmpSplit;

					int tmpNode = nearNode;
					nearNode = farNode;
					farNode = tmpNode;
				}

				if (tMin > tNearSplit && tMax < tFarSplit) {
					continue stackloop;
				}

				if (tMin > tNearSplit) {
					tMin = max(tMin, tFarSplit);
					node = farNode;
				} else if (tMax < tFarSplit) {
					tMax = min(tMax, tNearSplit);
					node = nearNode;
				} else {
					stackNodes[sp] = farNode;
					stackMin[sp] = max(tMin, tFarSplit);
					stackMax[sp] = tMax;
					sp++;
					tMax = min(tMax, tNearSplit);
					node = nearNode;
				}

				header = nodes[node];
				a = header & 3;
			}

			// a leaf
			int countMinus1 = header >>> 18;
			int leftIndex, rightIndex;
			if (countMinus1 != LEAF_SENTINEL) {
				leftIndex = (header >>> 2) & 0xFFFF;
				rightIndex = leftIndex + countMinus1;
			} else {
				leftIndex = nodes[node + 1];
				rightIndex = nodes[node + 2];
			}
			int hit = intersectTriangles(mesh, r, scratch.localRay, dirLen, geometry, leftIndex, rightIndex, v1, v2, v3, results, true);
			if (hit > 0) {
				cols += hit;
				if (results.isOnlyFirst())
					break;
				if (results.isClosestOnly() && r.limit < Float.POSITIVE_INFINITY)
					tLimit = padUp(r.limit / dirLen);
			}
		}
		return cols;
	}

	private static int intersectTriangles(Mesh mesh, Ray worldRay, Ray intersectRay, float dirLen, Geometry geometry, int leftIndex, int rightIndex,
		Vector3f v1, Vector3f v2, Vector3f v3, CollisionResults results, boolean localSpace) {
		int cols = 0;
		for (int i = leftIndex; i <= rightIndex; i++) {
			mesh.getTriangle(i, v1, v2, v3);
			if (!localSpace) {
				geometry.transformPoint(v1, v1);
				geometry.transformPoint(v2, v2);
				geometry.transformPoint(v3, v3);
			}
			float t = intersectRay.intersects(v1, v2, v3);
			if (!Float.isFinite(t))
				continue;

			float worldSpaceDist = t * dirLen;
			// fix invisible walls
			if (!(worldSpaceDist <= worldRay.limit)) // inverted check to catch Infinity/NaN as well
				continue;
			if (results.isClosestOnly() && results.size() > 0 && worldSpaceDist >= worldRay.limit)
				continue;
			Vector3f contactPoint = new Vector3f(worldRay.direction).multLocal(t).addLocal(worldRay.origin);
			Vector3f planeNormal = null;
			if (results.shouldCollectSurfaceNormals() || results.shouldInvalidateSlopingSurface() || results.shouldIgnoreSlopingSurface()) {
				if (localSpace) {
					geometry.transformPoint(v1, v1);
					geometry.transformPoint(v2, v2);
					geometry.transformPoint(v3, v3);
				}
				float e1x = v2.x - v1.x, e1y = v2.y - v1.y, e1z = v2.z - v1.z;
				float e2x = v3.x - v1.x, e2y = v3.y - v1.y, e2z = v3.z - v1.z;
				float nx = e1y * e2z - e1z * e2y;
				float ny = e1z * e2x - e1x * e2z;
				float nz = e1x * e2y - e1y * e2x;
				if (nz * nz < nx * nx + ny * ny) {
					if (results.shouldIgnoreSlopingSurface())
						continue;
					if (results.shouldInvalidateSlopingSurface())
						contactPoint.setZ(Float.NaN);
				}
				if (results.shouldCollectSurfaceNormals()) {
					planeNormal = new Vector3f(nx, ny, nz).normalizeLocal();
					if (planeNormal.z < 0)
						planeNormal.negateLocal();
				}
			}
			results.addCollision(new CollisionResult(contactPoint, worldSpaceDist, planeNormal, geometry));
			if (results.isClosestOnly() && worldSpaceDist < worldRay.limit)
				worldRay.limit = worldSpaceDist;
			cols++;
			if (results.isOnlyFirst())
				break;
		}
		return cols;
	}

	private static float padUp(float value) {
		return value + max(PLANE_EPS, ulp(value));
	}

	private static float padDown(float value) {
		return value - max(PLANE_EPS, ulp(value));
	}

}
