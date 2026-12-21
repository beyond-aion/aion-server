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

package com.aionemu.gameserver.geoEngine.scene;

import com.aionemu.gameserver.geoEngine.bounding.BoundingBox;
import com.aionemu.gameserver.geoEngine.bounding.BoundingVolume;
import com.aionemu.gameserver.geoEngine.collision.Collidable;
import com.aionemu.gameserver.geoEngine.collision.CollisionResults;
import com.aionemu.gameserver.geoEngine.collision.UnsupportedCollisionException;
import com.aionemu.gameserver.geoEngine.math.Matrix3f;
import com.aionemu.gameserver.geoEngine.math.Ray;
import com.aionemu.gameserver.geoEngine.math.Vector3f;

public non-sealed class Geometry extends Spatial {

	/**
	 * The mesh contained herein
	 */
	protected Mesh mesh;

	// Inlined 3x4 affine world transform (implicit bottom row [0, 0, 0, 1])
	protected float m00 = 1, m01, m02, m03;
	protected float m10, m11 = 1, m12, m13;
	protected float m20, m21, m22 = 1, m23;

	/**
	 * Do not use this constructor. Serialization purposes only.
	 */
	protected Geometry() {
	}

	/**
	 * Create a geometry node with mesh data.
	 * 
	 * @param name
	 *          The name of this geometry
	 * @param mesh
	 *          The mesh data for this geometry
	 */
	public Geometry(String name, Mesh mesh) {
		super(name);
		if (mesh == null)
			throw new NullPointerException();

		this.mesh = mesh;
	}

	@Override
	public int getVertexCount() {
		return mesh.getVertexCount();
	}

	@Override
	public int getTriangleCount() {
		return mesh.getTriangleCount();
	}

	public void setMesh(Mesh mesh) {
		this.mesh = mesh;
	}

	public Mesh getMesh() {
		return mesh;
	}

	/**
	 * @return The bounding volume of the mesh, in model space.
	 */
	public BoundingVolume getModelBound() {
		return mesh.getBound();
	}

	/**
	 * Updates the bounding volume of the mesh. Should be called when the mesh has been modified.
	 */
	@Override
	public void updateModelBound() {
	}

	public BoundingBox computeWorldBound(BoundingBox store) {
		BoundingBox modelBound = (BoundingBox) getModelBound();
		BoundingBox box = store != null ? store : new BoundingBox();
		double cx = modelBound.getCenterX(), cy = modelBound.getCenterY(), cz = modelBound.getCenterZ();
		double wcx = m00 * cx + m01 * cy + m02 * cz + m03;
		double wcy = m10 * cx + m11 * cy + m12 * cz + m13;
		double wcz = m20 * cx + m21 * cy + m22 * cz + m23;
		float fcx = (float) wcx, fcy = (float) wcy, fcz = (float) wcz;
		box.setCenter(fcx, fcy, fcz);
		double xe = modelBound.getXExtent(), ye = modelBound.getYExtent(), ze = modelBound.getZExtent();
		float ex = (float) (Math.abs(m00) * xe + Math.abs(m01) * ye + Math.abs(m02) * ze + Math.abs(wcx - fcx));
		float ey = (float) (Math.abs(m10) * xe + Math.abs(m11) * ye + Math.abs(m12) * ze + Math.abs(wcy - fcy));
		float ez = (float) (Math.abs(m20) * xe + Math.abs(m21) * ye + Math.abs(m22) * ze + Math.abs(wcz - fcz));
		box.setXExtent(ex + Math.ulp(Math.abs(fcx) + ex));
		box.setYExtent(ey + Math.ulp(Math.abs(fcy) + ey));
		box.setZExtent(ez + Math.ulp(Math.abs(fcz) + ez));
		return box;
	}

	public float getWorldCenterX() {
		BoundingBox modelBound = (BoundingBox) getModelBound();
		return m00 * modelBound.getCenterX() + m01 * modelBound.getCenterY() + m02 * modelBound.getCenterZ() + m03;
	}

	public float getWorldCenterY() {
		BoundingBox modelBound = (BoundingBox) getModelBound();
		return m10 * modelBound.getCenterX() + m11 * modelBound.getCenterY() + m12 * modelBound.getCenterZ() + m13;
	}

	public Vector3f transformPoint(Vector3f vec, Vector3f store) {
		float vx = vec.x, vy = vec.y, vz = vec.z;
		store.x = m00 * vx + m01 * vy + m02 * vz + m03;
		store.y = m10 * vx + m11 * vy + m12 * vz + m13;
		store.z = m20 * vx + m21 * vy + m22 * vz + m23;
		return store;
	}

	/**
	 * Transforms a world-space ray into this geometry's local (model) space by inverting the 3x4 affine world transform.
	 * {@code localDirection} is not normalized (its length reflects inverse scale).
	 */
	public void worldToLocalRay(Ray ray, Vector3f localOrigin, Vector3f localDirection) {
		float a00 = m11 * m22 - m12 * m21;
		float a01 = m02 * m21 - m01 * m22;
		float a02 = m01 * m12 - m02 * m11;
		float det = m00 * a00 + m10 * a01 + m20 * a02;
		if (!(Math.abs(det) > 0f))
			throw new ArithmeticException("This matrix cannot be inverted");
		float invDet = 1.0f / det;

		float a10 = m12 * m20 - m10 * m22;
		float a11 = m00 * m22 - m02 * m20;
		float a12 = m02 * m10 - m00 * m12;
		float a20 = m10 * m21 - m11 * m20;
		float a21 = m01 * m20 - m00 * m21;
		float a22 = m00 * m11 - m01 * m10;

		float ox = ray.origin.x - m03;
		float oy = ray.origin.y - m13;
		float oz = ray.origin.z - m23;
		localOrigin.x = (a00 * ox + a01 * oy + a02 * oz) * invDet;
		localOrigin.y = (a10 * ox + a11 * oy + a12 * oz) * invDet;
		localOrigin.z = (a20 * ox + a21 * oy + a22 * oz) * invDet;

		float dx = ray.direction.x, dy = ray.direction.y, dz = ray.direction.z;
		localDirection.x = (a00 * dx + a01 * dy + a02 * dz) * invDet;
		localDirection.y = (a10 * dx + a11 * dy + a12 * dz) * invDet;
		localDirection.z = (a20 * dx + a21 * dy + a22 * dz) * invDet;
	}

	@Override
	public void setModelBound(BoundingVolume modelBound) {
		mesh.setBound(modelBound);
	}

	public int collideWithClipped(Ray ray, float sceneMin, float sceneMax, CollisionResults results) {
		return mesh.collideWith(ray, this, sceneMin, sceneMax, results);
	}

	@Override
	public int collideWith(Collidable other, CollisionResults results) {
		if (other instanceof Ray ray) {
			BoundingBox box = computeWorldBound(new BoundingBox());
			long clip = box.clipRay(ray);
			if (clip < 0L)
				return 0;
			return mesh.collideWith(ray, this, Float.intBitsToFloat((int) (clip >>> 32)), Float.intBitsToFloat((int) clip), results);
		}
		throw new UnsupportedCollisionException();
	}

	@Override
	public void setTransform(Matrix3f rotation, Vector3f loc, Vector3f scale) {
		m00 = rotation.get(0, 0) * scale.x;
		m01 = rotation.get(0, 1) * scale.y;
		m02 = rotation.get(0, 2) * scale.z;
		m03 = loc.x;
		m10 = rotation.get(1, 0) * scale.x;
		m11 = rotation.get(1, 1) * scale.y;
		m12 = rotation.get(1, 2) * scale.z;
		m13 = loc.y;
		m20 = rotation.get(2, 0) * scale.x;
		m21 = rotation.get(2, 1) * scale.y;
		m22 = rotation.get(2, 2) * scale.z;
		m23 = loc.z;
	}

	@Override
	public byte getCollisionIntentions() {
		return mesh.getCollisionIntentions();
	}

	@Override
	public void setCollisionIntentions(byte collisionIntentions) {
		mesh.setCollisionIntentions(collisionIntentions);
	}

	public int getMaterialId() {
		return mesh.getMaterialId();
	}

	public void setMaterialId(byte materialId) {
		mesh.setMaterialId(materialId);
	}

	@Override
	public Geometry clone() throws CloneNotSupportedException {
		Geometry geometry = (Geometry) super.clone();
		geometry.parent = null;
		return geometry;
	}
}
