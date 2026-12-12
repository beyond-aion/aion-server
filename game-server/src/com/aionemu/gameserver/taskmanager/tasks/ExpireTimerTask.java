package com.aionemu.gameserver.taskmanager.tasks;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.aionemu.gameserver.model.Expirable;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.taskmanager.AbstractPeriodicTaskManager;

/**
 * @author Mr. Poke
 */
public class ExpireTimerTask extends AbstractPeriodicTaskManager {

	private final Map<Expirable, Player> expirables = new ConcurrentHashMap<>();

	public ExpireTimerTask() {
		super(1000);
	}

	public static ExpireTimerTask getInstance() {
		return SingletonHolder.instance;
	}

	public void registerExpirable(Expirable expirable, Player player) {
		registerExpirables(Collections.singletonList(expirable), player);
	}

	public void registerExpirables(Collection<? extends Expirable> expirables, Player player) {
		for (Expirable expirable : expirables) {
			if (expirable.getExpireTime() > 0)
				this.expirables.put(expirable, player);
		}
	}

	public void unregisterExpirables(Player player) {
		expirables.values().removeIf(owner -> player.equals(owner));
	}

	public void unregisterExpirable(Expirable expirable, Player player) {
		expirables.remove(expirable, player);
	}

	@Override
	public void run() {
		int timeNow = (int) (System.currentTimeMillis() / 1000);
		expirables.forEach((expirable, player) -> {
			int remainingSeconds = expirable.getExpireTime() - timeNow;
			if (remainingSeconds < 0 && expirable.canExpireNow()) {
				expirable.onExpire(player);
				unregisterExpirable(expirable, player);
			} else {
				switch (remainingSeconds) {
					case 1800, 900, 600, 300, 60 -> expirable.onBeforeExpire(player, remainingSeconds / 60);
				}
			}
		});
	}

	private static class SingletonHolder {

		protected static final ExpireTimerTask instance = new ExpireTimerTask();
	}
}
