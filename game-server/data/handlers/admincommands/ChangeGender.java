package admincommands;

import com.aionemu.gameserver.model.Gender;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.utils.chathandlers.AdminCommand;

/**
 * @author Birthright
 */
public class ChangeGender extends AdminCommand {

	public ChangeGender() {
		super("changegender", "Switches your gender.");
	}

	@Override
	public void execute(Player admin, String... params) {
		admin.getCommonData().setGender(admin.getGender() == Gender.MALE ? Gender.FEMALE : Gender.MALE);
		admin.getController().onChangedPlayerAttributes();
	}
}
