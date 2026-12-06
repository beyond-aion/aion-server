package com.aionemu.gameserver.world.zone;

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
		player.getController().addTask(TaskId.DROWN, ThreadPoolManager.getInstance().scheduleAtFixedRate(() -> {
			if (!isDrowning(player)) {
				player.getController().cancelTask(TaskId.DROWN);
				return;
			}
			int value = player.getLifeStats().getMaxHp() / 20;
			if (player.getLifeStats().reduceHp(TYPE.DROWNING, value, 0, LOG.REGULAR, player) == 0)
				player.getController().cancelTask(TaskId.DROWN);
		}, 0, DROWN_PERIOD));
	}
}
