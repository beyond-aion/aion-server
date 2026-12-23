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
	public static final int MAX_TRIS_PER_NODE = 21;
	private static final int NODE_STRIDE = 3;
	private static final int LEAF_AXIS = 3;
	private static final float PLANE_EPS = 0.0001f;
	private static final ThreadLocal<TraversalScratch> SCRATCH = ThreadLocal.withInitial(TraversalScratch::new);

	private static final class TraversalScratch {

		final Vector3f localOrigin = new Vector3f();
		final Vector3f localDirection = new Vector3f();
		final Vector3f v1 = new Vector3f();
		final Vector3f v2 = new Vector3f();
		final Vector3f v3 = new Vector3f();
		final int[] stackNodes = new int[128];
		final float[] stackMin = new float[128];
		final float[] stackMax = new float[128];
		final float[] origins = new float[3];
		final float[] invDirections = new float[3];
	}

	/**
	 * Flat DFS-preorder representation of the BIH tree (3 ints per node):
	 * - Internal node: [0] = (rightChildOffset << 2) | axis (0..2), [1] = floatBits(leftPlane), [2] = floatBits(rightPlane); left child is at offset + 3.
	 * - Leaf node: [0] = 3, [1] = leftIndex, [2] = rightIndex.
	 */
	private int[] nodes;
	private final Mesh mesh;

	public BIHTree(Mesh mesh) {
		this.mesh = mesh;
	}

	public void construct() {
		int numTris = mesh.getTriangleCount();
		NodeBuilder builder = new NodeBuilder(max(NODE_STRIDE, (numTris / 6) * NODE_STRIDE));
		Vector3f v1 = new Vector3f(), v2 = new Vector3f(), v3 = new Vector3f();
		Vector3f min = new Vector3f(), max = new Vector3f();
		float ex, ey, ez, cx, cy, cz;
		if (mesh.getBound() instanceof BoundingBox b) {
			ex = b.getXExtent() * 2f;
			ey = b.getYExtent() * 2f;
			ez = b.getZExtent() * 2f;
			cx = b.getCenterX();
			cy = b.getCenterY();
			cz = b.getCenterZ();
		} else {
			computeBounds(0, numTris - 1, min, max, v1, v2, v3);
			ex = max.x - min.x;
			ey = max.y - min.y;
			ez = max.z - min.z;
			cx = (min.x + max.x) * 0.5f;
			cy = (min.y + max.y) * 0.5f;
			cz = (min.z + max.z) * 0.5f;
		}
		createNode(0, numTris - 1, 0, ex, ey, ez, cx, cy, cz, builder, v1, v2, v3, min, max);
		nodes = builder.toArray();
	}

	private static final class NodeBuilder {

		int[] data;
		int size;

		NodeBuilder(int initialCapacity) {
			data = new int[initialCapacity];
		}

		int allocNode() {
			int offset = size;
			int nextSize = offset + NODE_STRIDE;
			if (nextSize > data.length)
				data = Arrays.copyOf(data, max(nextSize, data.length + (data.length >> 1)));
			size = nextSize;
			return offset;
		}

		int[] toArray() {
			return size == data.length ? data : Arrays.copyOf(data, size);
		}
	}

	private int sortTriangles(int l, int r, float split, int axis, Vector3f v1, Vector3f v2, Vector3f v3) {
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

	private float findCentroidMidpoint(int l, int r, int axis, Vector3f v1, Vector3f v2, Vector3f v3) {
		float minC = Float.POSITIVE_INFINITY;
		float maxC = Float.NEGATIVE_INFINITY;
		for (int i = l; i <= r; i++) {
			mesh.getTriangle(i, v1, v2, v3);
			float c = (v1.get(axis) + v2.get(axis) + v3.get(axis)) * (1f / 3f);
			if (c < minC)
				minC = c;
			if (c > maxC)
				maxC = c;
		}
		return minC < maxC ? (minC + maxC) * 0.5f : Float.NaN;
	}

	private void computeBounds(int l, int r, Vector3f min, Vector3f max, Vector3f v1, Vector3f v2, Vector3f v3) {
		min.set(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY);
		max.set(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY);
		for (int i = l; i <= r; i++) {
			mesh.getTriangle(i, v1, v2, v3);
			BoundingBox.checkMinMax(min, max, v1);
			BoundingBox.checkMinMax(min, max, v2);
			BoundingBox.checkMinMax(min, max, v3);
		}
	}

	private void createNode(int l, int r, int depth, float ex, float ey, float ez, float cx, float cy, float cz, NodeBuilder builder,
		Vector3f v1, Vector3f v2, Vector3f v3, Vector3f min, Vector3f max) {
		if ((r - l) < MAX_TRIS_PER_NODE || depth > MAX_TREE_DEPTH) {
			int offset = builder.allocNode();
			builder.data[offset] = LEAF_AXIS;
			builder.data[offset + 1] = l;
			builder.data[offset + 2] = r;
			return;
		}

		int axis = ex >= ey ? (ex >= ez ? 0 : 2) : (ey >= ez ? 1 : 2);
		float split = switch (axis) {
			case 0 -> cx;
			case 1 -> cy;
			default -> cz;
		};
		int pivot = sortTriangles(l, r, split, axis, v1, v2, v3);
		if (pivot <= l || pivot > r) {
			float centroidMid = findCentroidMidpoint(l, r, axis, v1, v2, v3);
			if (!Float.isNaN(centroidMid))
				pivot = sortTriangles(l, r, centroidMid, axis, v1, v2, v3);
			if (pivot <= l || pivot > r)
				pivot = (l + r + 1) >>> 1;
		}

		int offset = builder.allocNode();

		// Left child (immediately follows at offset + NODE_STRIDE)
		computeBounds(l, pivot - 1, min, max, v1, v2, v3);
		builder.data[offset + 1] = Float.floatToRawIntBits(max.get(axis));
		createNode(l, pivot - 1, depth + 1, max.x - min.x, max.y - min.y, max.z - min.z,
			(min.x + max.x) * 0.5f, (min.y + max.y) * 0.5f, (min.z + max.z) * 0.5f, builder, v1, v2, v3, min, max);

		// Right child
		int rightOffset = builder.size;
		builder.data[offset] = (rightOffset << 2) | axis;
		computeBounds(pivot, r, min, max, v1, v2, v3);
		builder.data[offset + 2] = Float.floatToRawIntBits(min.get(axis));
		createNode(pivot, r, depth + 1, max.x - min.x, max.y - min.y, max.z - min.z,
			(min.x + max.x) * 0.5f, (min.y + max.y) * 0.5f, (min.z + max.z) * 0.5f, builder, v1, v2, v3, min, max);
	}

	public static int collideLeaf(Mesh mesh, Ray ray, Geometry geometry, CollisionResults results) {
		int numTris = mesh.getTriangleCount();
		if (numTris == 0)
			return 0;
		TraversalScratch scratch = SCRATCH.get();
		return intersectTriangles(mesh, ray, ray.direction.length(), geometry, 0, numTris - 1, scratch.v1, scratch.v2, scratch.v3, results);
	}

	public int collideWith(Ray r, Geometry geometry, float sceneMin, float sceneMax, CollisionResults results) {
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
		origins[0] = localOrigin.x;
		origins[1] = localOrigin.y;
		origins[2] = localOrigin.z;
		float[] invDirections = scratch.invDirections;
		invDirections[0] = !(abs(localDirection.x) >= 1e-12f) ? 0f : 1f / localDirection.x;
		invDirections[1] = !(abs(localDirection.y) >= 1e-12f) ? 0f : 1f / localDirection.y;
		invDirections[2] = !(abs(localDirection.z) >= 1e-12f) ? 0f : 1f / localDirection.z;

		Vector3f v1 = scratch.v1, v2 = scratch.v2, v3 = scratch.v3;
		float dirLen = r.direction.length();
		int cols = 0;

		boolean closestOnly = results.isClosestOnly();
		int[] nodes = this.nodes;
		stackNodes[0] = 0;
		stackMin[0] = max(0f, padDown(sceneMin));
		stackMax[0] = sceneMax < Float.POSITIVE_INFINITY ? padUp(sceneMax) : sceneMax;
		int sp = 1;
		stackloop:
		while (sp > 0) {
			sp--;
			int node = stackNodes[sp];
			float tMin = stackMin[sp];
			float tMax = stackMax[sp];
			if (closestOnly && r.limit < Float.POSITIVE_INFINITY)
				tMax = min(tMax, padUp(r.limit));

			if (tMax < tMin)
				continue;

			int header = nodes[node];
			int a = header & 3;
			while (a != LEAF_AXIS) {
				// find the origin and direction value for the given axis
				float origin = origins[a];
				float invDirection = invDirections[a];
				float leftPlane = padUp(Float.intBitsToFloat(nodes[node + 1]));
				float rightPlane = padDown(Float.intBitsToFloat(nodes[node + 2]));
				int nearNode = node + NODE_STRIDE;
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
			cols += intersectTriangles(mesh, r, dirLen, geometry, nodes[node + 1], nodes[node + 2], v1, v2, v3, results);
			if (cols > 0 && results.isOnlyFirst())
				break;
		}
		return cols;
	}

	private static int intersectTriangles(Mesh mesh, Ray r, float dirLen, Geometry geometry, int leftIndex, int rightIndex, Vector3f v1, Vector3f v2, Vector3f v3,
		CollisionResults results) {
		int cols = 0;
		for (int i = leftIndex; i <= rightIndex; i++) {
			mesh.getTriangle(i, v1, v2, v3);
			geometry.transformPoint(v1, v1);
			geometry.transformPoint(v2, v2);
			geometry.transformPoint(v3, v3);
			float t = r.intersects(v1, v2, v3);
			if (!Float.isFinite(t))
				continue;

			float worldSpaceDist = t * dirLen;
			// fix invisible walls
			if (!(worldSpaceDist <= r.limit)) // inverted check to catch Infinity/NaN as well
				continue;
			if (results.isClosestOnly() && results.size() > 0 && worldSpaceDist >= r.limit)
				continue;
			Vector3f contactPoint = new Vector3f(r.direction).multLocal(t).addLocal(r.origin);
			Vector3f planeNormal = null;
			if (results.shouldCollectSurfaceNormals() || results.shouldInvalidateSlopingSurface()) {
				float e1x = v2.x - v1.x, e1y = v2.y - v1.y, e1z = v2.z - v1.z;
				float e2x = v3.x - v1.x, e2y = v3.y - v1.y, e2z = v3.z - v1.z;
				float nx = e1y * e2z - e1z * e2y;
				float ny = e1z * e2x - e1x * e2z;
				float nz = e1x * e2y - e1y * e2x;
				if (results.shouldInvalidateSlopingSurface() && nz * nz < nx * nx + ny * ny)
					contactPoint.setZ(Float.NaN);
				if (results.shouldCollectSurfaceNormals()) {
					planeNormal = new Vector3f(nx, ny, nz).normalizeLocal();
					if (planeNormal.z < 0)
						planeNormal.negateLocal();
				}
			}
			results.addCollision(new CollisionResult(contactPoint, worldSpaceDist, planeNormal, geometry));
			if (results.isClosestOnly() && worldSpaceDist < r.limit)
				r.limit = worldSpaceDist;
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
