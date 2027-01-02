package com.aionemu.gameserver.geoEngine.models;

import com.aionemu.gameserver.geoEngine.bounding.BoundingBox;
import com.aionemu.gameserver.geoEngine.collision.CollisionResults;
import com.aionemu.gameserver.geoEngine.math.Ray;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.geoEngine.scene.*;

/**
 * Horizontal grid over all objects of a map. Each cell lists the objects whose bounds touch it, so rays are only checked against objects near their
 * path.
 */
final class ObjectGrid {

	/** Smaller cells aren't faster but need much more memory. */
	private static final int CELL_SIZE = 32;
	/** Objects are also listed in cells they almost touch, so rounding differences when following a ray can't skip them. */
	private static final float PADDING = 0.05f;

	private final Spatial[] objects;
	private final float[] objectBounds; // min x, y, z, max x, y, z per object
	private final byte[] objectIntentions;
	private final BoundingBox bounds;
	private final float minX, minY;
	private final int sizeX, sizeY;
	private final int[] cellStarts; // index of the first entry in cellObjects per cell, followed by the total count
	private final short[] cellObjects;

	ObjectGrid(Spatial[] objects) {
		if (objects.length > 0x10000)
			throw new IllegalArgumentException("Too many objects for 16-bit cell indices: " + objects.length);
		this.objects = objects;
		objectBounds = new float[objects.length * 6];
		objectIntentions = new byte[objects.length];
		Vector3f min = new Vector3f(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY);
		Vector3f max = new Vector3f(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY);
		BoundingBox scratch = new BoundingBox();
		for (int i = 0, off = 0; i < objects.length; i++, off += 6) {
			BoundingBox box = getWorldBound(objects[i], scratch);
			objectBounds[off] = box.getCenterX() - box.getXExtent();
			objectBounds[off + 1] = box.getCenterY() - box.getYExtent();
			objectBounds[off + 2] = box.getCenterZ() - box.getZExtent();
			objectBounds[off + 3] = box.getCenterX() + box.getXExtent();
			objectBounds[off + 4] = box.getCenterY() + box.getYExtent();
			objectBounds[off + 5] = box.getCenterZ() + box.getZExtent();
			min.set(Math.min(min.x, objectBounds[off]), Math.min(min.y, objectBounds[off + 1]), Math.min(min.z, objectBounds[off + 2]));
			max.set(Math.max(max.x, objectBounds[off + 3]), Math.max(max.y, objectBounds[off + 4]), Math.max(max.z, objectBounds[off + 5]));
			objectIntentions[i] = objects[i].getCollisionIntentions();
			// the bounds of doors and shields are requested later on, the others are only needed here
			if (objects[i] instanceof Node node && !(node instanceof DoorNode || node instanceof ShieldNode))
				node.clearWorldBound();
		}
		min.subtractLocal(PADDING, PADDING, PADDING);
		max.addLocal(PADDING, PADDING, PADDING);
		bounds = new BoundingBox(min, max);
		minX = min.x;
		minY = min.y;
		sizeX = toCell(max.x - minX) + 1;
		sizeY = toCell(max.y - minY) + 1;

		int numCells = sizeX * sizeY;
		cellStarts = new int[numCells + 1];
		for (int i = 0; i < objects.length; i++) {
			int x0 = firstCellX(i), x1 = lastCellX(i), y0 = firstCellY(i), y1 = lastCellY(i);
			for (int x = x0; x <= x1; x++) {
				for (int y = y0; y <= y1; y++)
					cellStarts[x * sizeY + y]++;
			}
		}
		int sum = 0;
		for (int cell = 0; cell < numCells; cell++) {
			sum += cellStarts[cell];
			cellStarts[cell] = sum;
		}
		cellStarts[numCells] = sum;
		cellObjects = new short[sum];
		for (int i = objects.length - 1; i >= 0; i--) {
			int x0 = firstCellX(i), x1 = lastCellX(i), y0 = firstCellY(i), y1 = lastCellY(i);
			for (int x = x0; x <= x1; x++) {
				for (int y = y0; y <= y1; y++)
					cellObjects[--cellStarts[x * sizeY + y]] = (short) i;
			}
		}
	}

	private static BoundingBox getWorldBound(Spatial object, BoundingBox scratch) {
		if (object instanceof Geometry geometry)
			return geometry.computeWorldBound(scratch);
		Node node = (Node) object;
		if (node.getWorldBound() == null)
			node.mergeChildBounds();
		return (BoundingBox) node.getWorldBound();
	}

	private static int toCell(double offset) {
		return (int) (offset / CELL_SIZE);
	}

	private int firstCellX(int object) {
		return toCell(objectBounds[object * 6] - PADDING - minX);
	}

	private int firstCellY(int object) {
		return toCell(objectBounds[object * 6 + 1] - PADDING - minY);
	}

	private int lastCellX(int object) {
		return Math.min(toCell(objectBounds[object * 6 + 3] + PADDING - minX), sizeX - 1);
	}

	private int lastCellY(int object) {
		return Math.min(toCell(objectBounds[object * 6 + 4] + PADDING - minY), sizeY - 1);
	}

	/**
	 * Visits the cells along the ray in order, until its limit is reached. Hits tighten the limit if only the closest one is needed.
	 */
	int collideWith(Ray ray, CollisionResults results) {
		long clip = bounds.clipRay(ray);
		if (clip < 0L)
			return 0;
		float start = Float.intBitsToFloat((int) (clip >>> 32)), end = Float.intBitsToFloat((int) clip);
		double dx = ray.direction.x, dy = ray.direction.y;
		double startX = ray.origin.x + dx * start - minX, startY = ray.origin.y + dy * start - minY;
		int x = Math.clamp(toCell(startX), 0, sizeX - 1), y = Math.clamp(toCell(startY), 0, sizeY - 1);
		int endX = Math.clamp(toCell(ray.origin.x + dx * end - minX), 0, sizeX - 1);
		int endY = Math.clamp(toCell(ray.origin.y + dy * end - minY), 0, sizeY - 1);
		int stepX = endX > x ? 1 : -1, stepY = endY > y ? 1 : -1;
		// distances at which the ray enters the next column and row
		double nextX = x == endX ? Double.POSITIVE_INFINITY : start + ((stepX > 0 ? x + 1 : x) * CELL_SIZE - startX) / dx;
		double nextY = y == endY ? Double.POSITIVE_INFINITY : start + ((stepY > 0 ? y + 1 : y) * CELL_SIZE - startY) / dy;
		double distanceX = CELL_SIZE / Math.abs(dx), distanceY = CELL_SIZE / Math.abs(dy);
		int previousX = -1, previousY = -1, total = 0;
		while (true) {
			int cell = x * sizeY + y;
			if (cellStarts[cell] < cellStarts[cell + 1])
				total += collideWithCell(cell, previousX, previousY, ray, results);
			if (total > 0 && results.isOnlyFirst() || x == endX && y == endY || Math.min(nextX, nextY) > ray.getLimit())
				return total;
			previousX = x;
			previousY = y;
			if (nextX < nextY) {
				x += stepX;
				nextX = x == endX ? Double.POSITIVE_INFINITY : nextX + distanceX;
			} else {
				y += stepY;
				nextY = y == endY ? Double.POSITIVE_INFINITY : nextY + distanceY;
			}
		}
	}

	private int collideWithCell(int cell, int previousX, int previousY, Ray ray, CollisionResults results) {
		float limit = ray.getLimit();
		float ox = ray.origin.x, oy = ray.origin.y, oz = ray.origin.z;
		float dx = ray.direction.x, dy = ray.direction.y, dz = ray.direction.z;
		float invDx = Math.abs(dx) < Float.MIN_NORMAL ? 0f : 1f / dx;
		float invDy = Math.abs(dy) < Float.MIN_NORMAL ? 0f : 1f / dy;
		float invDz = Math.abs(dz) < Float.MIN_NORMAL ? 0f : 1f / dz;
		float[] bounds = objectBounds;
		byte req = results.getIntentions();
		int total = 0;
		for (int entry = cellStarts[cell], lastEntry = cellStarts[cell + 1]; entry < lastEntry; entry++) {
			int i = cellObjects[entry] & 0xFFFF;
			if ((objectIntentions[i] & req) == 0)
				continue;
			int off = i * 6;
			float tMin = 0f, tMax = limit;
			float b0 = bounds[off], b3 = bounds[off + 3];
			if (invDx == 0f) {
				if (!(ox >= b0 && ox <= b3))
					continue;
			} else {
				float t1 = (invDx > 0f ? b0 - ox : b3 - ox) * invDx;
				float t2 = (invDx > 0f ? b3 - ox : b0 - ox) * invDx;
				if (!(t1 <= tMax && t2 >= tMin))
					continue;
				if (t1 > tMin)
					tMin = t1;
				if (t2 < tMax)
					tMax = t2;
			}
			float b1 = bounds[off + 1], b4 = bounds[off + 4];
			if (invDy == 0f) {
				if (!(oy >= b1 && oy <= b4))
					continue;
			} else {
				float t1 = (invDy > 0f ? b1 - oy : b4 - oy) * invDy;
				float t2 = (invDy > 0f ? b4 - oy : b1 - oy) * invDy;
				if (!(t1 <= tMax && t2 >= tMin))
					continue;
				if (t1 > tMin)
					tMin = t1;
				if (t2 < tMax)
					tMax = t2;
			}
			float b2 = bounds[off + 2], b5 = bounds[off + 5];
			if (invDz == 0f) {
				if (!(oz >= b2 && oz <= b5))
					continue;
			} else {
				float t1 = (invDz > 0f ? b2 - oz : b5 - oz) * invDz;
				float t2 = (invDz > 0f ? b5 - oz : b2 - oz) * invDz;
				if (!(t1 <= tMax && t2 >= tMin))
					continue;
				if (t1 > tMin)
					tMin = t1;
				if (t2 < tMax)
					tMax = t2;
			}
			// objects cover a rectangle of cells and rays never turn back, so checked objects of earlier cells are always in the previous one too
			if (previousX >= 0 && previousX >= firstCellX(i) && previousX <= lastCellX(i) && previousY >= firstCellY(i) && previousY <= lastCellY(i))
				continue;
			int hits = objects[i] instanceof Geometry geometry
				? geometry.collideWithClipped(ray, tMin, tMax, results)
				: ((Node) objects[i]).collideWithNoBoundCheck(ray, tMin, tMax, results);
			if (hits > 0) {
				total += hits;
				if (results.isOnlyFirst())
					return total;
				limit = ray.getLimit();
			}
		}
		return total;
	}
}
