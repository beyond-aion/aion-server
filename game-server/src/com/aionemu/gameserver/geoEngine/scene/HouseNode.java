package com.aionemu.gameserver.geoEngine.scene;

public final class HouseNode extends DespawnableNode {

	private final int houseAddress;

	public HouseNode(int houseAddress) {
		this.houseAddress = houseAddress;
	}

	public int getHouseAddress() {
		return houseAddress;
	}

	@Override
	public HouseNode clone() throws CloneNotSupportedException {
		HouseNode node = new HouseNode(houseAddress);
		node.copyFrom(this);
		return node;
	}
}
