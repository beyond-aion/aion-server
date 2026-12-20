package quest;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

import com.aionemu.gameserver.model.EmotionType;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.network.aion.serverpackets.SM_EMOTION;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.services.QuestService;
import com.aionemu.gameserver.skillengine.SkillEngine;
import com.aionemu.gameserver.utils.PacketSendUtility;

/** Shared instance stages in Karamatis and Ataxiar. */
public abstract class AbyssCampaign extends AbstractQuestHandler {

	protected AbyssCampaign(int questId) {
		super(questId);
	}

	protected boolean claim(Npc npc) {
		return npc.getController().claimQuestEvent(questId);
	}

	protected boolean spawnBoss(Npc npc, int boss) {
		for (Npc enemy : npc.getWorldMapInstance().getNpcs(boss))
			if (!enemy.isDead())
				return true;
		return spawnNearby(boss, npc, 10) != null;
	}

	protected void setTemporaryStep(QuestEnv env, int step) {
		env.getPlayer().getQuestStateList().getQuestState(questId).setTemporaryQuestVar(step);
		updateQuestStatus(env);
	}

	protected boolean startFlight(QuestEnv env, int step, int flight, int firstSkill, int lastSkill) {
		Player player = env.getPlayer();
		if (player.isFlying()) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_QUEST_CANNOT_PROCESS_IN_FLIGHT());
			return true;
		}
		for (var item : workItems)
			removeQuestItem(env, item.getItemId(), item.getCount());
		setTemporaryStep(env, step);
		player.setState(CreatureState.FLYING);
		player.unsetState(CreatureState.ACTIVE);
		player.setFlightTeleportId(flight);
		PacketSendUtility.sendPacket(player, new SM_EMOTION(player, EmotionType.START_FLYTELEPORT, flight, 0));
		for (int id = firstSkill; id <= lastSkill; id++)
			SkillEngine.getInstance().applyEffectDirectly(id, player, player);
		return closeDialogWindow(env);
	}

	protected void forParty(QuestEnv env, int step, Consumer<QuestEnv> action) {
		forParty(env, qs -> qs.getQuestVars().getQuestVars() == step, action);
	}

	private void forParty(QuestEnv env, Predicate<QuestState> eligible, Consumer<QuestEnv> action) {
		Player player = env.getPlayer();
		var group = player.getPlayerGroup();
		if (group == null)
			return;
		for (Player member : group.getOnlineMembers()) {
			if (member == player || !QuestService.isInShareRange(player, member, 50))
				continue;
			QuestState qs = member.getQuestStateList().getQuestState(questId);
			if (qs == null || qs.getStatus() != QuestStatus.START)
				continue;
			if (eligible.test(qs))
				action.accept(new QuestEnv(env.getVisibleObject(), member, questId));
		}
	}

	protected List<QuestEnv> participants(QuestEnv env, Predicate<QuestState> eligible) {
		List<QuestEnv> participants = new ArrayList<>();
		participants.add(env);
		forParty(env, eligible, participants::add);
		return participants;
	}

	protected QuestState state(QuestEnv env) {
		return env.getPlayer().getQuestStateList().getQuestState(questId);
	}

	protected boolean countDefender(QuestEnv env, int step, int start, int boss) {
		int end = start + 50;
		Npc npc = (Npc) env.getVisibleObject();
		if (step < start || step >= end || env.getPlayer().isDead() || !claim(npc))
			return false;
		List<QuestEnv> party = participants(env, qs -> {
			int current = qs.getQuestVars().getQuestVars();
			return current >= start && current < end;
		});
		// Any member reaching the last kill synchronizes the party, regardless of team iteration order.
		boolean last = party.stream().anyMatch(peer -> state(peer).getQuestVars().getQuestVars() == end - 1);
		if (last && !spawnBoss(npc, boss))
			return false;
		for (QuestEnv peer : party)
			setTemporaryStep(peer, last ? end : state(peer).getQuestVars().getQuestVars() + 1);
		return true;
	}

	protected boolean defeatOrissan(QuestEnv env, int step, boolean saveSharedStep) {
		if (env.getPlayer().isDead() || !claim((Npc) env.getVisibleObject()))
			return false;
		setTemporaryStep(env, step + 1);
		forParty(env, step, peer -> {
			if (saveSharedStep)
				changeQuestStep(peer, step, step + 1);
			else
				setTemporaryStep(peer, step + 1);
		});
		return true;
	}

	@Override
	public void onLoginEvent(QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs != null && qs.isActive())
			player.getEffectController().removeNpcBuffs();
	}
}
