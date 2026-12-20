package ai.instance.tallocsHollow;

import com.aionemu.gameserver.ai.AIName;
import com.aionemu.gameserver.ai.poll.AIQuestion;
import com.aionemu.gameserver.model.gameobjects.Npc;

import ai.SummonerAI;

@AIName("quest_mosqua")
public class QuestMosquaAI extends SummonerAI {

	public QuestMosquaAI(Npc owner) {
		super(owner);
	}

	@Override
	public boolean ask(AIQuestion question) {
		// Keep kill credit for the timed quest without granting a second set of boss drops.
		return question != AIQuestion.REWARD_LOOT && super.ask(question);
	}
}
