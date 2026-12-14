package com.aionemu.gameserver.geoEngine.scene;

public final class HouseDoorNode extends ToggleableNode {

	private final int houseAddress;

	public HouseDoorNode(int houseAddress) {
		this.houseAddress = houseAddress;
	}

	public int getHouseAddress() {
		return houseAddress;
	}

	@Override
	public HouseDoorNode clone() throws CloneNotSupportedException {
		HouseDoorNode node = new HouseDoorNode(houseAddress);
		node.instances.or(instances);
		node.copyFrom(this);
		return node;
	}
}
