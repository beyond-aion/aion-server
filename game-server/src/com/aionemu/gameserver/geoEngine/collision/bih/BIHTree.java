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
import com.aionemu.gameserver.geoEngine.collision.Collidable;
import com.aionemu.gameserver.geoEngine.collision.CollisionResult;
import com.aionemu.gameserver.geoEngine.collision.CollisionResults;
import com.aionemu.gameserver.geoEngine.collision.UnsupportedCollisionException;
import com.aionemu.gameserver.geoEngine.math.Ray;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.geoEngine.scene.Geometry;
import com.aionemu.gameserver.geoEngine.scene.Mesh;
import com.aionemu.gameserver.geoEngine.utils.TempVars;

public class BIHTree {

	public static final int MAX_TREE_DEPTH = 100;
	public static final int MAX_TRIS_PER_NODE = 21;
	private static final int NODE_STRIDE = 3;
	private static final int LEAF_AXIS = 3;
	private static final float PLANE_EPS = 0.0001f;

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
		createNode(0, numTris - 1, 0, builder);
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

	private int sortTriangles(int l, int r, float split, int axis) {
		int pivot = l;
		int j = r;

		TempVars vars = TempVars.get();
		Vector3f v1 = vars.vect1, v2 = vars.vect2, v3 = vars.vect3;

		while (pivot <= j) {
			mesh.getTriangle(pivot, v1, v2, v3);
			if ((v1.get(axis) + v2.get(axis) + v3.get(axis)) * (1f / 3f) > split) {
				mesh.swapTriangles(pivot, j);
				--j;
			} else {
				++pivot;
			}
		}

		vars.release();
		return pivot;
	}

	private float findCentroidMidpoint(int l, int r, int axis) {
		TempVars vars = TempVars.get();
		Vector3f v1 = vars.vect1, v2 = vars.vect2, v3 = vars.vect3;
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
		vars.release();
		return minC < maxC ? (minC + maxC) * 0.5f : Float.NaN;
	}

	private float findAxisBound(int l, int r, int axis, boolean findMin) {
		TempVars vars = TempVars.get();
		Vector3f v1 = vars.vect1, v2 = vars.vect2, v3 = vars.vect3;
		float bound = findMin ? Float.POSITIVE_INFINITY : Float.NEGATIVE_INFINITY;
		for (int i = l; i <= r; i++) {
			mesh.getTriangle(i, v1, v2, v3);
			float a = v1.get(axis), b = v2.get(axis), c = v3.get(axis);
			if (findMin)
				bound = min(bound, min(a, min(b, c)));
			else
				bound = max(bound, max(a, max(b, c)));
		}
		vars.release();
		return bound;
	}

	private void createNode(int l, int r, int depth, NodeBuilder builder) {
		if ((r - l) < MAX_TRIS_PER_NODE || depth > MAX_TREE_DEPTH) {
			int offset = builder.allocNode();
			builder.data[offset] = LEAF_AXIS;
			builder.data[offset + 1] = l;
			builder.data[offset + 2] = r;
			return;
		}

		float ex, ey, ez, cx, cy, cz;
		if (depth == 0 && mesh.getBound() instanceof BoundingBox b) {
			ex = b.getXExtent() * 2f;
			ey = b.getYExtent() * 2f;
			ez = b.getZExtent() * 2f;
			cx = b.getCenterX();
			cy = b.getCenterY();
			cz = b.getCenterZ();
		} else {
			TempVars vars = TempVars.get();
			Vector3f min = vars.vect1.set(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY);
			Vector3f max = vars.vect2.set(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY);
			Vector3f v1 = vars.vect3, v2 = vars.vect4, v3 = vars.vect5;
			for (int i = l; i <= r; i++) {
				mesh.getTriangle(i, v1, v2, v3);
				BoundingBox.checkMinMax(min, max, v1);
				BoundingBox.checkMinMax(min, max, v2);
				BoundingBox.checkMinMax(min, max, v3);
			}
			ex = max.x - min.x;
			ey = max.y - min.y;
			ez = max.z - min.z;
			cx = (min.x + max.x) * 0.5f;
			cy = (min.y + max.y) * 0.5f;
			cz = (min.z + max.z) * 0.5f;
			vars.release();
		}
		int axis = ex >= ey ? (ex >= ez ? 0 : 2) : (ey >= ez ? 1 : 2);
		float split = switch (axis) {
			case 0 -> cx;
			case 1 -> cy;
			default -> cz;
		};
		int pivot = sortTriangles(l, r, split, axis);
		if (pivot <= l || pivot > r) {
			float centroidMid = findCentroidMidpoint(l, r, axis);
			if (!Float.isNaN(centroidMid))
				pivot = sortTriangles(l, r, centroidMid, axis);
			if (pivot <= l || pivot > r)
				pivot = (l + r + 1) >>> 1;
		}

		int offset = builder.allocNode();

		// Left child (immediately follows at offset + NODE_STRIDE)
		float leftPlane = findAxisBound(l, pivot - 1, axis, false);
		builder.data[offset + 1] = Float.floatToRawIntBits(leftPlane);
		createNode(l, pivot - 1, depth + 1, builder);

		// Right child
		int rightOffset = builder.size;
		builder.data[offset] = (rightOffset << 2) | axis;
		float rightPlane = findAxisBound(pivot, r, axis, true);
		builder.data[offset + 2] = Float.floatToRawIntBits(rightPlane);
		createNode(pivot, r, depth + 1, builder);
	}

	public static int collideLeaf(Mesh mesh, Collidable other, Geometry geometry, CollisionResults results) {
		if (other instanceof Ray ray) {
			int numTris = mesh.getTriangleCount();
			if (numTris == 0)
				return 0;
			TempVars vars = TempVars.get();
			int cols = intersectTriangles(mesh, ray, geometry, 0, numTris - 1, vars.vect3, vars.vect4, vars.vect5, vars.vect6, results);
			vars.release();
			return cols;
		}
		throw new UnsupportedCollisionException();
	}

	private int collideWithRay(Ray r, Geometry geometry, CollisionResults results) {
		CollisionResults wbCollisions = new CollisionResults(results.getIntentions(), results.getInstanceId(), false);
		geometry.getWorldBound().collideWith(r, wbCollisions);
		int collisions = 0;
		boolean originInside = geometry.getWorldBound().intersects(r.getOrigin());
		// if worldBound intersects ray origin and there are no collisions it means ray starts and ends inside/on worldBound
		if (wbCollisions.size() > 0 || originInside) {
			float tMin = 0;
			float tMax = r.getLimit();
			if (wbCollisions.size() > 0) {
				tMin = wbCollisions.getClosestCollision().getDistance();
				tMax = wbCollisions.getFarthestCollision().getDistance();
				if (tMax <= 0)
					tMax = r.getLimit();
				else if (tMin == tMax) {
					if (originInside)
						tMin = 0;
					else
						tMax = r.getLimit();
				}

				if (tMin <= 0)
					tMin = 0;

				if (r.getLimit() < Float.POSITIVE_INFINITY)
					tMax = Math.min(tMax, r.getLimit());
			}

			collisions += intersectWhere(r, geometry, tMin, tMax, results);
		}
		return collisions;
	}

	private int intersectWhere(Ray r, Geometry geometry, float sceneMin, float sceneMax, CollisionResults results) {
		TempVars vars = TempVars.get();
		int[] stackNodes = vars.bihStackNodes;
		float[] stackMin = vars.bihStackMin;
		float[] stackMax = vars.bihStackMax;

		Vector3f localOrigin = vars.vect1;
		Vector3f localDirection = vars.vect2;
		geometry.worldToLocalRay(r, localOrigin, localDirection);
		if (!Float.isFinite(localOrigin.x) || !Float.isFinite(localOrigin.y) || !Float.isFinite(localOrigin.z)
			|| !Float.isFinite(localDirection.x) || !Float.isFinite(localDirection.y) || !Float.isFinite(localDirection.z)) {
			vars.release();
			return 0;
		}

		float[] origins = vars.bihOrigins;
		origins[0] = localOrigin.x;
		origins[1] = localOrigin.y;
		origins[2] = localOrigin.z;
		float[] invDirections = vars.bihInvDirections;
		invDirections[0] = !(abs(localDirection.x) >= 1e-12f) ? 0f : 1f / localDirection.x;
		invDirections[1] = !(abs(localDirection.y) >= 1e-12f) ? 0f : 1f / localDirection.y;
		invDirections[2] = !(abs(localDirection.z) >= 1e-12f) ? 0f : 1f / localDirection.z;

		Vector3f v1 = vars.vect3, v2 = vars.vect4, v3 = vars.vect5;
		int cols = 0;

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
			cols += intersectTriangles(mesh, r, geometry, nodes[node + 1], nodes[node + 2], v1, v2, v3, vars.vect6, results);
			if (cols > 0 && results.isOnlyFirst())
				break;
		}
		vars.release();
		return cols;
	}

	private static int intersectTriangles(Mesh mesh, Ray r, Geometry geometry, int leftIndex, int rightIndex, Vector3f v1, Vector3f v2, Vector3f v3,
		Vector3f tempContactPoint, CollisionResults results) {
		int cols = 0;
		for (int i = leftIndex; i <= rightIndex; i++) {
			mesh.getTriangle(i, v1, v2, v3);
			geometry.transformPoint(v1, v1);
			geometry.transformPoint(v2, v2);
			geometry.transformPoint(v3, v3);
			float t = r.intersects(v1, v2, v3);
			if (Float.isInfinite(t))
				continue;

			tempContactPoint.set(r.getDirection()).multLocal(t).addLocal(r.getOrigin());
			float worldSpaceDist = r.getOrigin().distance(tempContactPoint);
			// fix invisible walls
			if (!(worldSpaceDist <= r.limit)) // inverted check to catch Infinity/NaN as well
				continue;
			boolean collectSurfaceNormals = results.shouldCollectSurfaceNormals();
			Vector3f planeNormal = collectSurfaceNormals ? CollisionResult.upwardNormal(v1, v2, v3) : null;
			if (results.shouldInvalidateSlopingSurface()) {
				// taken from https://www.scratchapixel.com/lessons/3d-basic-rendering/ray-tracing-rendering-a-triangle/geometry-of-a-triangle
				if (planeNormal == null)
					planeNormal = v2.subtractLocal(v1).crossLocal(v3.subtractLocal(v1)).normalizeLocal();
				double elevationAngleRad = Math.acos(Math.min(Math.abs(planeNormal.z), 1f));
				if (elevationAngleRad > results.getSlopingSurfaceAngleRad())
					tempContactPoint.setZ(Float.NaN);
			}
			results.addCollision(new CollisionResult(new Vector3f(tempContactPoint), worldSpaceDist, collectSurfaceNormals ? planeNormal : null));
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

	public int collideWith(Collidable other, Geometry geometry, CollisionResults results) {
		if (other instanceof Ray ray) {
			return collideWithRay(ray, geometry, results);
		}
		throw new UnsupportedCollisionException();
	}

}
