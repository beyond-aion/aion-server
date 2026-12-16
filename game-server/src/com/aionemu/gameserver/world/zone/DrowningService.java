package com.aionemu.gameserver.world.zone;

import java.util.concurrent.ScheduledFuture;

import com.aionemu.gameserver.model.TaskId;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ATTACK_STATUS.LOG;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ATTACK_STATUS.TYPE;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * Players drown while they stand on or below a surface with the no breathing material (see
 * {@link com.aionemu.gameserver.geoEngine.models.GeoMap#getMaterialAt GeoMap.getMaterialAt}). They lose 5% of their max HP every second
 * unless they fly (see {@link com.aionemu.gameserver.world.geo.GeoService#isInNoBreathingMaterial GeoService.isInNoBreathingMaterial}).
 * 
 * @author ATracer, Birthright
 */
public class DrowningService {

	private static final long DROWN_PERIOD = 1000;

	/**
	 * Starts drowning the player if needed. Called on every move, the drowning task re-checks the position every second and ends itself.
	 */
	public static void checkDrowning(Player player) {
		if (!player.getController().hasTask(TaskId.DROWN) && isDrowning(player))
			startDrowning(player);
	}

	private static boolean isDrowning(Player player) {
		return player.isSpawned() && !player.isDead() && !player.isUsingFlightTransporterOrWindstream()
			&& GeoService.getInstance().isInNoBreathingMaterial(player);
	}

	private static void startDrowning(Player player) {
		ScheduledFuture<?> task = ThreadPoolManager.getInstance().scheduleAtFixedRate(() -> {
			if (!isDrowning(player) || drown(player))
				player.getController().cancelTask(TaskId.DROWN);
		}, DROWN_PERIOD, DROWN_PERIOD);
		if (!player.getController().addTaskIfNotScheduled(TaskId.DROWN, task)) {
			task.cancel(false);
			return;
		}
		if (drown(player))
			player.getController().cancelTask(TaskId.DROWN);
	}

	private static boolean drown(Player player) {
		int value = player.getLifeStats().getMaxHp() / 20;
		return player.getLifeStats().reduceHp(TYPE.DROWNING, value, 0, LOG.REGULAR, player) == 0;
	}
}
