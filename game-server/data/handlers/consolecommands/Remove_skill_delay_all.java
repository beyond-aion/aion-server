package consolecommands;

import com.aionemu.gameserver.model.gameobjects.player.CustomPlayerState;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.network.aion.serverpackets.SM_LAUNCHER_ARGS;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.chathandlers.ConsoleCommand;

import admincommands.RemoveCd;

/**
 * @author Neon
 */
public class Remove_skill_delay_all extends ConsoleCommand {

	public Remove_skill_delay_all() {
		super("remove_skill_delay_all", "Toggles skill and map teleport cooldowns.", """
			1 - Enables skill, item and map teleport cooldowns.
			0 - Clears and disables skill and map teleport cooldowns.
			""");
	}

	@Override
	public void execute(Player player, String... params) {
		if (params.length == 0 || !params[0].equals("0") && !params[0].equals("1")) {
			sendInfo(player);
			return;
		}
		if (params[0].equals("1")) {
			player.unsetCustomState(CustomPlayerState.NO_SKILL_COOLDOWN_MODE);
			sendInfo(player, "Skill and map teleport cooldowns have been enabled.");
			// ideally, the itemcooltime command should handle it but the 'On' GM panel button only sends this command
			player.unsetCustomState(CustomPlayerState.NO_ITEM_COOLDOWN_MODE);
			sendInfo(player, "Cooldown times of all items have been recovered.");
		} else if (params[0].equals("0")) {
			player.setCustomState(CustomPlayerState.NO_SKILL_COOLDOWN_MODE);
			if (player.getHotspot().hasCooldown() || player.getSkillCoolDowns() != null && !player.getSkillCoolDowns().isEmpty()) {
				// The GM panel hides cooldowns before sending this command, so temporarily show them for the reset packets.
				PacketSendUtility.sendPacket(player, SM_LAUNCHER_ARGS.cvars("g_ignoreUICoolTime=0"));
				RemoveCd.removeSkillCooldowns(player);
				player.getHotspot().resetCooldown();
				PacketSendUtility.sendPacket(player, SM_LAUNCHER_ARGS.cvars("g_ignoreUICoolTime=1"));
			}
			sendInfo(player, "Skill and map teleport cooldowns have been disabled.");
		}
	}
}
