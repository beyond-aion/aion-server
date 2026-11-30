package com.aionemu.gameserver.services.reward;

import java.awt.*;
import java.time.LocalDate;
import java.time.Month;
import java.util.*;
import java.util.List;

import com.aionemu.gameserver.configs.main.EventsConfig;
import com.aionemu.gameserver.dao.AdventDAO;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.templates.item.ItemTemplate;
import com.aionemu.gameserver.model.templates.rewards.RewardItem;
import com.aionemu.gameserver.services.item.ItemService;
import com.aionemu.gameserver.utils.ChatUtil;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.chathandlers.ChatProcessor;
import com.aionemu.gameserver.utils.time.ServerTime;

/**
 * @author Nathan, Estrayl, Neon, Sykra
 */
public class AdventService {

	private static final AdventService instance = new AdventService();
	private final Map<Integer, List<RewardItem>> rewards = new HashMap<>();

	private AdventService() {
		addReward(1, 160010201, 25); // [Event] Solorius Cookie
		addReward(2, 125040213, 1); // Solorius Pompom Tuque
		addReward(3, 186000409, 100); // Daeva's Respite Coin
		addReward(4, 166020003, 10); // [Event] Empyrean Lord's Enchantment Stone (omega)
		addReward(5, 188051879, 1); // Solorius Furniture Set Box
		addReward(6, 190020236, 1); // Mini Hyperion Egg (30 days)
		addReward(7, 188051293, 1); // [Event] 12 Solorius Polar Bear Form Candy (Elyos)
		addReward(7, 188051294, 1); // [Event] 12 Solorius Polar Bear Form Candy (Asmodians)
		addReward(8, 186000237, 1000); // Ancient Coin
		addReward(9, 169620072, 2); // AP Boost Charm II - 30%
		addReward(10, 188050006, 5); // Green Solorius Stocking (Elyos)
		addReward(10, 188050009, 5); // Green Solorius Stocking (Asmodians)
		addReward(11, 166500005, 5); // [Event] Amplification Stone
		addReward(12, 170390117, 1); // Solorius Garden Snowman
		addReward(13, 188050004, 5); // Red Solorius Stocking (Elyos)
		addReward(13, 188050007, 5); // Red Solorius Stocking (Asmodians)
		addReward(14, 188053113, 3); // Ahserion's Flight Ancient Manastone Bundle
		addReward(15, 188053666, 3); // [Event] Ceramium Medal Box
		addReward(16, 186000236, 100); // Blood Mark
		addReward(17, 125045339, 1); // Glowing Rudolph Nose
		addReward(18, 166030007, 5); // [Event] Tempering Solution
		addReward(19, 164002167, 25); // [Event] Drana Coffee
		addReward(20, 171130036, 1); // Cozy Winter Camp Wallpaper
		addReward(20, 171130040, 1); // Cozy Winter Camp Floor
		addReward(21, 188053610, 5); // [Event] Level 70 Composite Manastone Bundle
		addReward(22, 188054014, 10); // [Event] Lunahare Kisk Box
		addReward(23, 166150019, 5); // Assured Greater Felicitous Socketing (Mythic)
		addReward(24, 190100128, 1); // Snowkissed Aetherboard
		addReward(24, 188053109, 1); // Ahserion's Equipment Box
	}

	private void addReward(int day, int itemId, long itemCount) {
		rewards.computeIfAbsent(day, _ -> new ArrayList<>()).add(new RewardItem(itemId, itemCount));
	}

	public void onLogin(Player player) {
		if (!EventsConfig.ENABLE_ADVENT_CALENDAR)
			return;
		LocalDate today = ServerTime.now().toLocalDate();
		if (!isAdventSeason(today))
			return;
		if (!ChatProcessor.getInstance().isCommandAllowed(player, "advent"))
			return;
		int day = today.getDayOfMonth();
		if (!rewards.containsKey(day) || rewards.get(day).isEmpty() || !AdventDAO.canReceiveReward(player, today))
			return;
		PacketSendUtility.sendMessage(player,
			"You can open your advent calendar door for today!" + "\nType in .advent to redeem todays reward on this character.\n"
				+ ChatUtil.color("ATTENTION:", Color.PINK) + " Only one character per account can receive this reward!");
	}

	public boolean isAdventSeason() {
		return isAdventSeason(ServerTime.now().toLocalDate());
	}

	private boolean isAdventSeason(LocalDate date) {
		return date.getMonth() == Month.DECEMBER && date.getDayOfMonth() <= 24;
	}

	public void redeemReward(Player player) {
		LocalDate today = ServerTime.now().toLocalDate();
		int day = today.getDayOfMonth();
		List<RewardItem> todaysRewards = rewards.get(day);

		if (!isAdventSeason(today) || todaysRewards == null || todaysRewards.isEmpty()) {
			PacketSendUtility.sendMessage(player, "There is no advent calendar door for today.");
			return;
		}

		if (!AdventDAO.canReceiveReward(player, today)) {
			PacketSendUtility.sendMessage(player, "You have already opened today's advent calendar door on this account.");
			return;
		}

		long regularCubeItems = todaysRewards.stream()
			.map(r -> DataManager.ITEM_DATA.getItemTemplate(r.getId()))
			.filter(r -> r.getExtraInventoryId() <= 0)
			.filter(r -> r.getRace() != player.getOppositeRace())
			.count();
		if (player.getInventory().getFreeSlots() < regularCubeItems) {
			PacketSendUtility.sendMessage(player, "You don't have enough free slots in your inventory.");
			return;
		}

		if (!AdventDAO.storeLastReceivedDay(player, today)) {
			PacketSendUtility.sendMessage(player, "Sorry. Some shugo broke our database, please report this in our bugtracker :(");
			return;
		}

		for (RewardItem item : todaysRewards) {
			if (DataManager.ITEM_DATA.getItemTemplate(item.getId()).getRace() == player.getOppositeRace())
				continue;
			ItemService.addItem(player, item.getId(), item.getCount(), true);
		}
	}

	public void showTodaysReward(Player player) {
		LocalDate today = ServerTime.now().toLocalDate();
		List<RewardItem> todaysRewards = rewards.get(today.getDayOfMonth());
		if (today.getMonth() != Month.DECEMBER || todaysRewards == null || todaysRewards.isEmpty()) {
			PacketSendUtility.sendMessage(player, "There is no advent calendar door for today.");
			return;
		}

		StringBuilder sb = new StringBuilder("Today's advent calendar reward(s):\n");

		for (Iterator<RewardItem> iter = todaysRewards.iterator(); iter.hasNext();) {
			int id = iter.next().getId();
			ItemTemplate template = DataManager.ITEM_DATA.getItemTemplate(id);
			if (template != null && template.getRace() == player.getOppositeRace())
				continue;
			sb.append(ChatUtil.item(id)).append(iter.hasNext() ? ", " : "");
		}
		PacketSendUtility.sendMessage(player, sb.toString());
	}

	public static AdventService getInstance() {
		return instance;
	}
}
