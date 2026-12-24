package ai.instance.aturamSkyFortress;

import com.aionemu.gameserver.ai.AIName;
import com.aionemu.gameserver.ai.poll.AIQuestion;
import com.aionemu.gameserver.model.gameobjects.Npc;

import ai.GeneralNpcAI;

/**
 * @author Birthright
 */
@AIName("balaur_spy_crystal")
public class BalaurSpyCrystalAI extends GeneralNpcAI {

	public BalaurSpyCrystalAI(Npc owner) {
		super(owner);
	}

	@Override
	public boolean ask(AIQuestion question) {
		return switch (question) {
			// the crystal hovers above a pedestal, whose edge hides the crystal's center from players in melee range
			case CONSIDER_BOUNDS_IN_CAN_SEE_CHECK_WHEN_ATTACKED -> true;
			default -> super.ask(question);
		};
	}
}
