package com.aionemu.gameserver.geoEngine.scene;

public final class TownObjectNode extends ToggleableNode {

	private final int townId;
	private byte levelBitMask;

	public TownObjectNode(int townId, byte level) {
		this.townId = townId;
		if (level > 8)
			throw new IllegalArgumentException(level + " doesn't fit in bit mask");
		this.levelBitMask = level < 1 ? 0 : (byte) (1 << (level - 1));
	}

	public int getTownId() {
		return townId;
	}

	public void addLevel(int level) {
		levelBitMask |= (byte) (1 << (level - 1));
	}

	public void updateToLevel(int level) {
		int mask = 1 << (level - 1);
		setActive(1, (levelBitMask & mask) != 0);
	}

	@Override
	public TownObjectNode clone() throws CloneNotSupportedException {
		TownObjectNode node = new TownObjectNode(townId, (byte) 0);
		node.levelBitMask = levelBitMask;
		node.instances.or(instances);
		node.copyFrom(this);
		return node;
	}
}
