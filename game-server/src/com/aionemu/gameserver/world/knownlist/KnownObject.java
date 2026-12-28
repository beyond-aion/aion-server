package com.aionemu.gameserver.world.knownlist;

import java.util.Objects;

import com.aionemu.gameserver.model.gameobjects.VisibleObject;

public class KnownObject {

	private final VisibleObject object;
	private volatile boolean visible;
	private volatile boolean removed;
	private volatile KnownObject counterpart;

	public KnownObject(VisibleObject object) {
		this.object = object;
	}

	public VisibleObject get() {
		return object;
	}

	public boolean isVisible() {
		return visible;
	}

	boolean updateVisible(boolean visible) {
		synchronized (this) {
			if (this.visible != visible) {
				this.visible = visible;
				return true;
			}
		}
		return false;
	}

	/**
	 * Same as {@code get().getKnownList().sees(owner)}, but looks the owner up only once instead of on each call.
	 *
	 * @param owner
	 *          the owner of the list this known object is in
	 */
	boolean sees(VisibleObject owner) {
		KnownObject counterpart = this.counterpart;
		if (counterpart == null || counterpart.removed) {
			counterpart = object.getKnownList().knownObjects.get(owner);
			this.counterpart = counterpart;
		}
		return counterpart != null && counterpart.visible;
	}

	void setRemoved() {
		removed = true;
		counterpart = null;
	}

	@Override
	public boolean equals(Object o) {
		if (o == null || getClass() != o.getClass())
			return false;
		KnownObject that = (KnownObject) o;
		return Objects.equals(object, that.object);
	}

	@Override
	public int hashCode() {
		return Objects.hashCode(object);
	}

	@Override
	public String toString() {
		return object.getName() + " (objectId: " + object.getObjectId() + ", visible: " + visible +")";
	}
}
