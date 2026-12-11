package com.aionemu.gameserver.services.player;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

import com.aionemu.gameserver.configs.main.CustomConfig;
import com.aionemu.gameserver.model.SellLimit;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.items.storage.Storage.ShopSale;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.services.cron.CronService;
import com.aionemu.gameserver.utils.PacketSendUtility;

/**
 * @author Source, Neon
 */
public class PlayerLimitService {

	private static final ConcurrentHashMap<Integer, Long> sellLimit = new ConcurrentHashMap<>();

	public static boolean sellWithinLimit(Player player, List<ShopSale> unitSales, Predicate<List<ShopSale>> sell) {
		if (unitSales.isEmpty())
			return false;
		if (!CustomConfig.LIMITS_ENABLED) {
			List<ShopSale> allowed = new ArrayList<>(unitSales.size());
			for (ShopSale sale : unitSales) {
				if (sale.reward() < 0 || sale.count() <= 0 || sale.reward() > Long.MAX_VALUE / sale.count())
					break;
				allowed.add(new ShopSale(sale.item(), sale.count(), sale.reward() * sale.count()));
			}
			return !allowed.isEmpty() && sell.test(allowed);
		}

		synchronized (player.getAccount()) {
			int accountId = player.getAccount().getId();
			long startLimit = sellLimit.computeIfAbsent(accountId, id -> SellLimit.getSellLimit(player));
			long limit = startLimit;
			List<ShopSale> allowed = new ArrayList<>(unitSales.size());
			for (ShopSale sale : unitSales) {
				long itemPrice = sale.reward();
				long itemCount = sale.count();
				if (itemPrice < 0 || itemCount <= 0)
					break;
				if (itemPrice == 0) {
					allowed.add(new ShopSale(sale.item(), itemCount, 0));
					continue;
				}
				long possibleCount = Math.max(0, limit / itemPrice);
				if (CustomConfig.LIMITS_ENABLE_DYNAMIC_CAP && possibleCount < itemCount)
					possibleCount++;
				if (possibleCount == 0 || limit == 0) {
					PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_MSG_DAY_CANNOT_SELL_NPC(limit));
					break;
				}
				long useCount = Math.min(possibleCount, itemCount);
				if (itemPrice > Long.MAX_VALUE / useCount)
					break;
				allowed.add(new ShopSale(sale.item(), useCount, itemPrice * useCount));
				limit = useCount > limit / itemPrice ? 0 : limit - itemPrice * useCount;
			}
			if (allowed.isEmpty() || !sell.test(allowed))
				return false;
			if (limit != startLimit)
				sellLimit.replace(accountId, startLimit, limit);
			return true;
		}
	}

	public void scheduleUpdate() {
		CronService.getInstance().schedule(() -> sellLimit.clear(), CustomConfig.LIMITS_UPDATE, true);
	}

	public static PlayerLimitService getInstance() {
		return SingletonHolder.instance;
	}

	private static class SingletonHolder {

		protected static final PlayerLimitService instance = new PlayerLimitService();
	}

}
