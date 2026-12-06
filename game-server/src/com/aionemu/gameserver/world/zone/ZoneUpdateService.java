package com.aionemu.gameserver.world.zone;

import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.taskmanager.AbstractFIFOPeriodicTaskManager;

/**
 * TODO Remove this delayed revalidation. The zone type checks of Creature (isInsideZoneType, isInsideFlyZone, isInsidePvPZone) mirror ZoneInstance
 * membership and are up to 500 ms behind the position. Turn them into queries of the zone tree at the current position first, then find out when
 * the enter and leave handlers of zones with handlers (quests, sieges, instances) must fire before dropping this task.
 *
 * @author ATracer
 */
public class ZoneUpdateService extends AbstractFIFOPeriodicTaskManager<Creature> {

	private ZoneUpdateService() {
		super(500);
	}

	@Override
	protected void callTask(Creature creature) {
		// validate all zones irrespective of the current zone
		creature.revalidateZones();
	}

	@Override
	protected String getCalledMethodName() {
		return "ZoneUpdateService()";
	}

	public static ZoneUpdateService getInstance() {
		return SingletonHolder.instance;
	}

	private static class SingletonHolder {

		protected static final ZoneUpdateService instance = new ZoneUpdateService();
	}

}
