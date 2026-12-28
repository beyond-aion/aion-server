package com.aionemu.gameserver.world;

import com.aionemu.gameserver.model.gameobjects.VisibleObject;

/**
 * Position of object in the world.
 * 
 * @author -Nemesiss-
 */
public class WorldPosition {

	private final int mapId;
	private MapRegion mapRegion;
	private float x, y, z;
	/**
	 * Counts everything that moves the object or takes it out of the world, so a move calculated from an earlier position can tell that it is outdated.
	 */
	private int version;

	/**
	 * Value from 0 to 120 (120==0 actually)
	 */
	private byte heading;

	public WorldPosition(int mapId) {
		this.mapId = mapId;
	}

	public WorldPosition(int mapId, float x, float y, float z, byte h) {
		this(mapId, x, y, z, h, null);
	}

	public WorldPosition(int mapId, float x, float y, float z, byte h, MapRegion mapRegion) {
		if (mapId <= 0)
			throw new IllegalArgumentException("mapId must be greater than 0");
		this.mapId = mapId;
		this.x = x;
		this.y = y;
		this.z = z;
		this.heading = h;
		this.mapRegion = mapRegion;
	}

	public int getMapId() {
		return mapId;
	}

	public float getX() {
		return x;
	}

	public float getY() {
		return y;
	}

	public float getZ() {
		return z;
	}

	public MapRegion getMapRegion() {
		return mapRegion;
	}

	public boolean isMapRegionActive() {
		return mapRegion == null ? false : mapRegion.isActive();
	}

	public int getInstanceId() {
		return mapRegion == null ? 1 : mapRegion.getParent().getInstanceId();
	}

	/**
	 * @return The world id the client knows this map instance by: the map id plus the channel (instance id - 1), negated on personal maps.
	 */
	public int getClientWorldId() {
		int worldId = mapId + getInstanceId() - 1;
		WorldMapType worldMapType = WorldMapType.getWorld(mapId);
		return worldMapType != null && worldMapType.isPersonal() ? -worldId : worldId;
	}

	public boolean isInstanceMap() {
		return mapRegion != null && mapRegion.getParent().getParent().isInstanceType();
	}

	public byte getHeading() {
		return heading;
	}

	public WorldMapInstance getWorldMapInstance() {
		return mapRegion.getParent();
	}

	/**
	 * Registers the object in the region of its current coordinates. Threads moving it at the same time could otherwise leave it registered in the
	 * regions of both, or bring it back into the region of a position it has already left.
	 *
	 * @return The region the object is in now, or null if it has left this position.
	 */
	synchronized MapRegion updateMapRegion(VisibleObject object) {
		if (!object.isSpawned() || object.getPosition() != this)
			return null;
		MapRegion newRegion = mapRegion.getParent().getRegion(x, y, z);
		if (newRegion != null && newRegion != mapRegion) {
			mapRegion.remove(object);
			newRegion.add(object);
			mapRegion = newRegion;
		}
		return mapRegion;
	}

	/**
	 * Takes the object out of the world, moves calculated before have no effect anymore.
	 *
	 * @return The region the object was in
	 */
	synchronized MapRegion leaveMapRegion(VisibleObject object) {
		version++;
		object.setIsSpawned(false);
		if (mapRegion != null)
			mapRegion.remove(object);
		return mapRegion;
	}

	public synchronized int getVersion() {
		return version;
	}

	/**
	 * Sets the position unless something else has moved the object since {@link #getVersion()} returned the given version.
	 *
	 * @return False if the position was left as it is.
	 */
	synchronized boolean setXYZH(float newX, float newY, float newZ, byte newHeading, int expectedVersion) {
		if (version != expectedVersion)
			return false;
		setXYZH(newX, newY, newZ, newHeading);
		return true;
	}

	public synchronized void setXYZH(Float newX, Float newY, Float newZ, Byte newHeading) {
		version++;
		if (newX != null)
			x = newX;
		if (newY != null)
			y = newY;
		if (newZ != null)
			z = newZ;
		if (newHeading != null)
			heading = newHeading;
	}

	public synchronized void setZ(float z) {
		version++;
		this.z = z;
	}

	public void setH(byte h) {
		this.heading = h;
	}

	@Override
	public int hashCode() {
		final int prime = 31;
		int result = 1;
		result = prime * result + heading;
		result = prime * result + mapId;
		result = prime * result + Float.floatToIntBits(x);
		result = prime * result + Float.floatToIntBits(y);
		result = prime * result + Float.floatToIntBits(z);
		return result;
	}

	@Override
	public boolean equals(Object obj) {
		if (this == obj)
			return true;
		if (!(obj instanceof WorldPosition other))
			return false;
		return this.mapId == other.mapId && this.x == other.x && this.y == other.y && this.z == other.z && this.heading == other.heading;
	}

	@Override
	public String toString() {
		return "WorldPosition [mapId=" + mapId + ", x=" + x + ", y=" + y + ", z=" + z + ", heading=" + heading + "]";
	}

	public String toCoordString() {
		return "Map ID: " + mapId + ", Instance ID: " + getInstanceId() + ", X: " + x + ", Y: " + y + ", Z: " + z + ", Heading: " + heading;
	}
}
