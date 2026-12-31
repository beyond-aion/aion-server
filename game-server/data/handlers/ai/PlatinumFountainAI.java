package ai;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.ai.AIName;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.services.item.ItemService;
import com.aionemu.gameserver.utils.PacketSendUtility;

/**
 * @author Luzien
 */
@AIName("fountain")
public class PlatinumFountainAI extends ActionItemNpcAI {

	public PlatinumFountainAI(Npc owner) {
		super(owner);
	}

	@Override
	protected void handleDialogStart(Player player) {
		if (player.getInventory().getItemCountByItemId(186000030) > 0) {
			super.handleDialogStart(player);
			PacketSendUtility.sendMessage(player, "Test your luck and toss a gold coin into the well!");
		} else
			PacketSendUtility.sendMessage(player, "You do not have any Gold Medals to toss into the Fountain.");
	}

	@Override
	protected void handleUseItemFinish(Player player) {
		if (!player.getInventory().decreaseByItemId(186000030, 1))
			return;

		if (Rnd.chance() < 10) {
			ItemService.addItem(player, 186000096, 1);
			PacketSendUtility.sendMessage(player, "Lucky you! A pure Platinum Medal has popped out of the fountain just for you!");
		} else {
			ItemService.addItem(player, 182005205, 1);
			PacketSendUtility.sendMessage(player, "Unfortunately, you only found an old, rusty medal. Better luck next time!");
		}
	}
}
