package com.aionemu.gameserver.geoEngine.scene;

import com.aionemu.gameserver.geoEngine.collision.Collidable;
import com.aionemu.gameserver.geoEngine.collision.CollisionResults;
import com.aionemu.gameserver.geoEngine.collision.IgnoreProperties;
import com.aionemu.gameserver.model.siege.SiegeLocation;
import com.aionemu.gameserver.model.siege.SiegeRace;
import com.aionemu.gameserver.services.SiegeService;

public final class ShieldNode extends DespawnableNode {

	private int siegeLocationId;

	public int getSiegeLocationId() {
		return siegeLocationId;
	}

	public void setSiegeLocationId(int siegeLocationId) {
		this.siegeLocationId = siegeLocationId;
	}

	@Override
	public int collideWith(Collidable other, CollisionResults results) {
		if (siegeLocationId == 0) // not registered by ShieldService
			return 0;
		IgnoreProperties ignoreProperties = results.getIgnoreProperties();
		if (ignoreProperties == IgnoreProperties.ANY_RACE)
			return 0;
		SiegeLocation loc = SiegeService.getInstance().getSiegeLocation(siegeLocationId);
		if (loc != null) {
			if (!loc.isUnderShield())
				return 0;
			if (ignoreProperties != null && ignoreProperties.getRace() != null) {
				if (loc.getRace() != SiegeRace.BALAUR && ignoreProperties.getRace().getRaceId() == loc.getRace().getRaceId())
					return 0;
				if (loc.getRace() == SiegeRace.BALAUR && ignoreProperties.getRace() == IgnoreProperties.BALAUR.getRace())
					return 0;
			}
		}
		return super.collideWith(other, results);
	}

	@Override
	public ShieldNode clone() throws CloneNotSupportedException {
		ShieldNode node = new ShieldNode();
		node.siegeLocationId = siegeLocationId;
		node.copyFrom(this);
		return node;
	}

	@Override
	public String toString() {
		return "LocId=" + siegeLocationId + "; Name=" + name + "; Bounds=" + worldBound;
	}
}
