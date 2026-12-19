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

package com.aionemu.gameserver.geoEngine.bounding;

import java.nio.FloatBuffer;

import com.aionemu.gameserver.geoEngine.collision.Collidable;
import com.aionemu.gameserver.geoEngine.collision.CollisionResult;
import com.aionemu.gameserver.geoEngine.collision.CollisionResults;
import com.aionemu.gameserver.geoEngine.collision.UnsupportedCollisionException;
import com.aionemu.gameserver.geoEngine.math.Ray;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.geoEngine.utils.TempVars;

/**
 * <code>BoundingBox</code> defines an axis-aligned cube that defines a container for a group of vertices of a
 * particular piece of geometry. This box defines a center and extents from that center along the x, y and z axis. <br>
 * <br>
 * A typical usage is to allow the class define the center and radius by calling either <code>containAABB</code> or
 * <code>averagePoints</code>. A call to <code>computeFramePoint</code> in turn calls <code>containAABB</code>.
 * 
 * @author Joshua Slack
 * @version $Id: BoundingBox.java,v 1.50 2007/09/22 16:46:35 irrisor Exp $
 */
public class BoundingBox extends BoundingVolume {

	float xExtent, yExtent, zExtent;

	public BoundingBox() {
	}

	/**
	 * Contstructor instantiates a new <code>BoundingBox</code> object with given specs.
	 */
	public BoundingBox(Vector3f c, float x, float y, float z) {
		this.centerX = c.x;
		this.centerY = c.y;
		this.centerZ = c.z;
		this.xExtent = x;
		this.yExtent = y;
		this.zExtent = z;
	}

	public BoundingBox(BoundingBox source) {
		this.centerX = source.centerX;
		this.centerY = source.centerY;
		this.centerZ = source.centerZ;
		this.xExtent = source.xExtent;
		this.yExtent = source.yExtent;
		this.zExtent = source.zExtent;
	}

	public BoundingBox(Vector3f min, Vector3f max) {
		setMinMax(min, max);
	}

	@Override
	public Type getType() {
		return Type.AABB;
	}

	/**
	 * <code>computeFromPoints</code> creates a new Bounding Box from a given set of points. It uses the
	 * <code>containAABB</code> method as default.
	 * 
	 * @param points
	 *          the points to contain.
	 */
	@Override
	public void computeFromPoints(FloatBuffer points) {
		containAABB(points);
	}

	public static void checkMinMax(Vector3f min, Vector3f max, Vector3f point) {
		if (point.x < min.x)
			min.x = point.x;
		if (point.x > max.x)
			max.x = point.x;
		if (point.y < min.y)
			min.y = point.y;
		if (point.y > max.y)
			max.y = point.y;
		if (point.z < min.z)
			min.z = point.z;
		if (point.z > max.z)
			max.z = point.z;
	}

	/**
	 * <code>containAABB</code> creates a minimum-volume axis-aligned bounding box of the points, then selects the
	 * smallest enclosing sphere of the box with the sphere centered at the boxes center.
	 * 
	 * @param points
	 *          the list of points.
	 */
	public void containAABB(FloatBuffer points) {
		if (points == null)
			return;

		if (points.limit() <= 2) // we need at least a 3 float vector
			throw new IllegalArgumentException();

		float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
		float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;

		TempVars vars = TempVars.get();
		Vector3f vect1 = vars.vect1;
		for (int i = 0; i < points.limit();) {
			vect1.x = points.get(i++);
			vect1.y = points.get(i++);
			vect1.z = points.get(i++);
			if (vect1.x < minX)
				minX = vect1.x;
			if (vect1.x > maxX)
				maxX = vect1.x;

			if (vect1.y < minY)
				minY = vect1.y;
			if (vect1.y > maxY)
				maxY = vect1.y;

			if (vect1.z < minZ)
				minZ = vect1.z;
			if (vect1.z > maxZ)
				maxZ = vect1.z;
		}
		vars.release();

		centerX = (minX + maxX) * 0.5f;
		centerY = (minY + maxY) * 0.5f;
		centerZ = (minZ + maxZ) * 0.5f;

		xExtent = enclosingExtent(centerX, minX, maxX);
		yExtent = enclosingExtent(centerY, minY, maxY);
		zExtent = enclosingExtent(centerZ, minZ, maxZ);
	}

	/**
	 * <code>mergeLocal</code> combines this sphere with a second bounding sphere locally. Altering this sphere to contain
	 * both the original and the additional sphere volumes;
	 * 
	 * @param volume
	 *          the sphere to combine with this sphere.
	 * @return this
	 */
	@Override
	public BoundingVolume mergeLocal(BoundingVolume volume) {
		if (volume == null) {
			return this;
		}

		switch (volume.getType()) {
			case AABB: {
				BoundingBox vBox = (BoundingBox) volume;
				return mergeLocal(vBox.centerX, vBox.centerY, vBox.centerZ, vBox.xExtent, vBox.yExtent, vBox.zExtent);
			}

			// case OBB: {
			// return mergeOBB((OrientedBoundingBox) volume);
			// }

			default:
				return null;
		}
	}

	/**
	 * Combines this bounding box locally with a second bounding box described by its center and extents.
	 */
	private BoundingBox mergeLocal(float boxCenterX, float boxCenterY, float boxCenterZ, float boxX, float boxY, float boxZ) {
		if (xExtent == Float.POSITIVE_INFINITY || boxX == Float.POSITIVE_INFINITY) {
			centerX = 0;
			xExtent = Float.POSITIVE_INFINITY;
		} else {
			float low = centerX - xExtent;
			if (low > boxCenterX - boxX) {
				low = boxCenterX - boxX;
			}
			float high = centerX + xExtent;
			if (high < boxCenterX + boxX) {
				high = boxCenterX + boxX;
			}
			centerX = (low + high) / 2;
			xExtent = enclosingExtent(centerX, low, high);
		}

		if (yExtent == Float.POSITIVE_INFINITY || boxY == Float.POSITIVE_INFINITY) {
			centerY = 0;
			yExtent = Float.POSITIVE_INFINITY;
		} else {
			float low = centerY - yExtent;
			if (low > boxCenterY - boxY) {
				low = boxCenterY - boxY;
			}
			float high = centerY + yExtent;
			if (high < boxCenterY + boxY) {
				high = boxCenterY + boxY;
			}
			centerY = (low + high) / 2;
			yExtent = enclosingExtent(centerY, low, high);
		}

		if (zExtent == Float.POSITIVE_INFINITY || boxZ == Float.POSITIVE_INFINITY) {
			centerZ = 0;
			zExtent = Float.POSITIVE_INFINITY;
		} else {
			float low = centerZ - zExtent;
			if (low > boxCenterZ - boxZ) {
				low = boxCenterZ - boxZ;
			}
			float high = centerZ + zExtent;
			if (high < boxCenterZ + boxZ) {
				high = boxCenterZ + boxZ;
			}
			centerZ = (low + high) / 2;
			zExtent = enclosingExtent(centerZ, low, high);
		}

		return this;
	}

	/**
	 * <code>clone</code> creates a new BoundingBox object containing the same data as this one.
	 * 
	 * @param store
	 *          where to store the cloned information. if null or wrong class, a new store is created.
	 * @return the new BoundingBox
	 */
	@Override
	public BoundingBox clone(BoundingVolume store) {
		BoundingBox rVal;
		if (store != null && store.getType() == Type.AABB)
			rVal = (BoundingBox) store;
		else
			rVal = new BoundingBox();
		rVal.centerX = centerX;
		rVal.centerY = centerY;
		rVal.centerZ = centerZ;
		rVal.xExtent = xExtent;
		rVal.yExtent = yExtent;
		rVal.zExtent = zExtent;
		return rVal;
	}

	/**
	 * <code>toString</code> returns the string representation of this object. The form is:
	 * "Radius: RRR.SSSS Center: <Vector>".
	 * 
	 * @return the string representation of this.
	 */
	@Override
	public String toString() {
		return getClass().getSimpleName() + " [Center: (" + centerX + ", " + centerY + ", " + centerZ + ")  xExtent: " + xExtent + "  yExtent: " + yExtent + "  zExtent: " + zExtent + "]";
	}

	/**
	 * intersects determines if this Bounding Box intersects with another given bounding volume. If so, true is returned,
	 * otherwise, false is returned.
	 * 
	 * @see com.aionemu.gameserver.geoEngine.bounding.jme.bounding.BoundingVolume#intersects(com.aionemu.gameserver.geoEngine.bounding.jme.bounding.BoundingVolume)
	 */
	@Override
	public boolean intersects(BoundingVolume bv) {
		return bv.intersectsBoundingBox(this);
	}

	/**
	 * determines if this bounding box intersects a given bounding box. If the two boxes intersect in any way, true is
	 * returned. Otherwise, false is returned.
	 * 
	 * @see com.aionemu.gameserver.geoEngine.bounding.jme.bounding.BoundingVolume#intersectsBoundingBox(com.aionemu.gameserver.geoEngine.bounding.jme.bounding.BoundingBox)
	 */
	@Override
	public boolean intersectsBoundingBox(BoundingBox bb) {
		if (centerX + xExtent < bb.centerX - bb.xExtent || centerX - xExtent > bb.centerX + bb.xExtent)
			return false;
		else if (centerY + yExtent < bb.centerY - bb.yExtent || centerY - yExtent > bb.centerY + bb.yExtent)
			return false;
		else if (centerZ + zExtent < bb.centerZ - bb.zExtent || centerZ - zExtent > bb.centerZ + bb.zExtent)
			return false;
		else
			return true;
	}

	/**
	 * determines if this bounding box intersects with a given ray object. If an intersection has occurred, true is
	 * returned, otherwise false is returned.
	 * 
	 * @see com.aionemu.gameserver.geoEngine.bounding.BoundingVolume#intersects(Ray)
	 */
	@Override
	public boolean intersects(Ray ray) {
		TempVars vars = TempVars.get();
		Vector3f diff = vars.vect1.set(ray.origin.x - centerX, ray.origin.y - centerY, ray.origin.z - centerZ);

		float[] fWdU = vars.fWdU;
		float[] fAWdU = vars.fAWdU;
		float[] fDdU = vars.fDdU;
		float[] fADdU = vars.fADdU;
		float[] fAWxDdU = vars.fAWxDdU;

		fWdU[0] = ray.getDirection().dot(Vector3f.UNIT_X);
		fAWdU[0] = Math.abs(fWdU[0]);
		fDdU[0] = diff.dot(Vector3f.UNIT_X);
		fADdU[0] = Math.abs(fDdU[0]);
		if (fADdU[0] > xExtent && fDdU[0] * fWdU[0] >= 0.0) {
			vars.release();
			return false;
		}

		fWdU[1] = ray.getDirection().dot(Vector3f.UNIT_Y);
		fAWdU[1] = Math.abs(fWdU[1]);
		fDdU[1] = diff.dot(Vector3f.UNIT_Y);
		fADdU[1] = Math.abs(fDdU[1]);
		if (fADdU[1] > yExtent && fDdU[1] * fWdU[1] >= 0.0) {
			vars.release();
			return false;
		}

		fWdU[2] = ray.getDirection().dot(Vector3f.UNIT_Z);
		fAWdU[2] = Math.abs(fWdU[2]);
		fDdU[2] = diff.dot(Vector3f.UNIT_Z);
		fADdU[2] = Math.abs(fDdU[2]);
		if (fADdU[2] > zExtent && fDdU[2] * fWdU[2] >= 0.0) {
			vars.release();
			return false;
		}

		Vector3f wCrossD = ray.getDirection().cross(diff, vars.vect2);

		fAWxDdU[0] = Math.abs(wCrossD.dot(Vector3f.UNIT_X));
		float rhs = yExtent * fAWdU[2] + zExtent * fAWdU[1];
		if (fAWxDdU[0] > rhs) {
			vars.release();
			return false;
		}

		fAWxDdU[1] = Math.abs(wCrossD.dot(Vector3f.UNIT_Y));
		rhs = xExtent * fAWdU[2] + zExtent * fAWdU[0];
		if (fAWxDdU[1] > rhs) {
			vars.release();
			return false;
		}

		fAWxDdU[2] = Math.abs(wCrossD.dot(Vector3f.UNIT_Z));
		rhs = xExtent * fAWdU[1] + yExtent * fAWdU[0];
		if (fAWxDdU[2] > rhs) {
			vars.release();
			return false;
		}

		vars.release();
		return true;
	}

	/**
	 * @see com.aionemu.gameserver.geoEngine.bounding.BoundingVolume#intersectsWhere(Ray)
	 */
	private int collideWithRay(Ray ray, CollisionResults results) {
		float limit = ray.getLimit();
		if (!(limit >= 0f))
			return 0;
		float tNear = Float.NEGATIVE_INFINITY;
		float tFar = Float.POSITIVE_INFINITY;

		float ox = ray.origin.x, dx = ray.direction.x;
		float minX = centerX - xExtent, maxX = centerX + xExtent;
		if (dx == 0f) {
			if (!(ox >= minX && ox <= maxX))
				return 0;
		} else {
			float t1 = dx > 0f ? (minX - ox) / dx : (maxX - ox) / dx;
			float t2 = dx > 0f ? (maxX - ox) / dx : (minX - ox) / dx;
			if (!(t1 <= tFar && t2 >= tNear))
				return 0;
			if (t1 > tNear)
				tNear = t1;
			if (t2 < tFar)
				tFar = t2;
		}

		float oy = ray.origin.y, dy = ray.direction.y;
		float minY = centerY - yExtent, maxY = centerY + yExtent;
		if (dy == 0f) {
			if (!(oy >= minY && oy <= maxY))
				return 0;
		} else {
			float t1 = dy > 0f ? (minY - oy) / dy : (maxY - oy) / dy;
			float t2 = dy > 0f ? (maxY - oy) / dy : (minY - oy) / dy;
			if (!(t1 <= tFar && t2 >= tNear))
				return 0;
			if (t1 > tNear)
				tNear = t1;
			if (t2 < tFar)
				tFar = t2;
		}

		float oz = ray.origin.z, dz = ray.direction.z;
		float minZ = centerZ - zExtent, maxZ = centerZ + zExtent;
		if (dz == 0f) {
			if (!(oz >= minZ && oz <= maxZ))
				return 0;
		} else {
			float t1 = dz > 0f ? (minZ - oz) / dz : (maxZ - oz) / dz;
			float t2 = dz > 0f ? (maxZ - oz) / dz : (minZ - oz) / dz;
			if (!(t1 <= tFar && t2 >= tNear))
				return 0;
			if (t1 > tNear)
				tNear = t1;
			if (t2 < tFar)
				tFar = t2;
		}

		int hits = 0;
		if (tNear >= 0f && tNear <= limit && Float.isFinite(tNear)) {
			float d = tNear == 0f ? 0f : tNear;
			results.addCollision(new CollisionResult(new Vector3f(ray.direction).multLocal(d).addLocal(ray.origin), d));
			hits++;
			if (results.isOnlyFirst())
				return 1;
		}
		if (tFar > tNear && tFar >= 0f && tFar <= limit && Float.isFinite(tFar)) {
			float d = tFar == 0f ? 0f : tFar;
			results.addCollision(new CollisionResult(new Vector3f(ray.direction).multLocal(d).addLocal(ray.origin), d));
			hits++;
		}
		return hits;
	}

	@Override
	public int collideWith(Collidable other, CollisionResults results) {
		if (other instanceof Ray ray) {
			return collideWithRay(ray, results);
		}
		throw new UnsupportedCollisionException("With: " + other.getClass().getSimpleName());
	}

	@Override
	public boolean contains(Vector3f point) {
		return Math.abs(centerX - point.x) < xExtent && Math.abs(centerY - point.y) < yExtent && Math.abs(centerZ - point.z) < zExtent;
	}

	@Override
	public boolean intersects(Vector3f point) {
		return Math.abs(centerX - point.x) <= xExtent && Math.abs(centerY - point.y) <= yExtent && Math.abs(centerZ - point.z) <= zExtent;
	}

	@Override
	public float distanceToEdge(Vector3f point) {
		// compute coordinates of point in box coordinate system
		TempVars vars = TempVars.get();
		Vector3f closest = vars.vect1.set(point.x - centerX, point.y - centerY, point.z - centerZ);

		// project test point onto box
		float sqrDistance = 0.0f;
		float delta;

		if (closest.x < -xExtent) {
			delta = closest.x + xExtent;
			sqrDistance += delta * delta;
		} else if (closest.x > xExtent) {
			delta = closest.x - xExtent;
			sqrDistance += delta * delta;
		}

		if (closest.y < -yExtent) {
			delta = closest.y + yExtent;
			sqrDistance += delta * delta;
		} else if (closest.y > yExtent) {
			delta = closest.y - yExtent;
			sqrDistance += delta * delta;
		}

		if (closest.z < -zExtent) {
			delta = closest.z + zExtent;
			sqrDistance += delta * delta;
		} else if (closest.z > zExtent) {
			delta = closest.z - zExtent;
			sqrDistance += delta * delta;
		}

		vars.release();
		return (float) Math.sqrt(sqrDistance);
	}

	/**
	 * Query extent.
	 * 
	 * @param store
	 *          where extent gets stored - null to return a new vector
	 * @return store / new vector
	 */
	public Vector3f getExtent(Vector3f store) {
		if (store == null) {
			store = new Vector3f();
		}
		store.set(xExtent, yExtent, zExtent);
		return store;
	}

	public float getXExtent() {
		return xExtent;
	}

	public float getYExtent() {
		return yExtent;
	}

	public float getZExtent() {
		return zExtent;
	}

	public void setXExtent(float xExtent) {
		if (xExtent < 0)
			throw new IllegalArgumentException();

		this.xExtent = xExtent;
	}

	public void setYExtent(float yExtent) {
		if (yExtent < 0)
			throw new IllegalArgumentException();

		this.yExtent = yExtent;
	}

	public void setZExtent(float zExtent) {
		if (zExtent < 0)
			throw new IllegalArgumentException();

		this.zExtent = zExtent;
	}

	public Vector3f getMin(Vector3f store) {
		if (store == null) {
			store = new Vector3f();
		}
		store.set(centerX - xExtent, centerY - yExtent, centerZ - zExtent);
		return store;
	}

	public Vector3f getMax(Vector3f store) {
		if (store == null) {
			store = new Vector3f();
		}
		store.set(centerX + xExtent, centerY + yExtent, centerZ + zExtent);
		return store;
	}

	public void setMinMax(Vector3f min, Vector3f max) {
		centerX = (max.x + min.x) * 0.5f;
		centerY = (max.y + min.y) * 0.5f;
		centerZ = (max.z + min.z) * 0.5f;
		xExtent = enclosingExtent(centerX, min.x, max.x);
		yExtent = enclosingExtent(centerY, min.y, max.y);
		zExtent = enclosingExtent(centerZ, min.z, max.z);
	}

	private static float enclosingExtent(float center, float min, float max) {
		float lo = Math.min(min, max);
		float hi = Math.max(min, max);
		float extent = Math.max(hi - center, center - lo);
		if (center - extent > lo || center + extent < hi)
			extent = Math.nextUp(extent);
		return extent;
	}

	@Override
	public float getVolume() {
		return (8 * xExtent * yExtent * zExtent);
	}
}
