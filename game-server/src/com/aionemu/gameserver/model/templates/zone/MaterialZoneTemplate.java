package com.aionemu.gameserver.model.templates.zone;

import com.aionemu.gameserver.geoEngine.bounding.BoundingBox;
import com.aionemu.gameserver.geoEngine.scene.Spatial;

/**
 * @author Rolandas, Neon
 */
public class MaterialZoneTemplate extends ZoneTemplate {

	public MaterialZoneTemplate(Spatial geometry, int mapId) {
		mapid = mapId;
		setXmlName(geometry.getName());
		BoundingBox box = (BoundingBox) geometry.getWorldBound();
		// don't use polygons for small areas, they are bugged in Java API
		if (geometry.getName().contains("CYLINDER") || geometry.getName().contains("CONE") || geometry.getName().contains("H_COLUME")) {
			areaType = AreaType.CYLINDER;
			float r = (float) Math.sqrt(box.getXExtent() * box.getXExtent() + box.getYExtent() * box.getYExtent());
			cylinder = new Cylinder(box.getCenterX(), box.getCenterY(), r + 1, box.getCenterZ() + box.getZExtent() + 1, box.getCenterZ() - box.getZExtent() - 1);
		} else if (geometry.getName().contains("SEMISPHERE")) {
			areaType = AreaType.SEMISPHERE;
			semisphere = new Semisphere(box.getCenterX(), box.getCenterY(), box.getCenterZ(), calculateDistanceFromCenterToCorner(box) + 1);
		} else {
			areaType = AreaType.SPHERE;
			sphere = new Sphere(box.getCenterX(), box.getCenterY(), box.getCenterZ(), calculateDistanceFromCenterToCorner(box) + 1);
		}
	}

	private float calculateDistanceFromCenterToCorner(BoundingBox box) {
		// all corners are the same distance from the center of the box
		float distanceFromCenterToEdgeSquared = box.getXExtent() * box.getXExtent() + box.getYExtent() * box.getYExtent();
		float distanceFromCenterToConerSquared = distanceFromCenterToEdgeSquared + box.getZExtent() * box.getZExtent();
		return (float) Math.sqrt(distanceFromCenterToConerSquared);
	}
}
