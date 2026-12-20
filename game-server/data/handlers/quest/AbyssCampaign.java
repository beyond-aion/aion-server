package quest;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;

import com.aionemu.gameserver.controllers.NpcController;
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

	private final Set<NpcController> handled = Collections.newSetFromMap(new WeakHashMap<>());

	protected AbyssCampaign(int questId) {
		super(questId);
	}

	// Team kills arrive once per member. A dying guardian can also trigger a second callback from the same hit.
	protected boolean claim(Npc npc) {
		synchronized (handled) {
			return handled.add(npc.getController());
		}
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

	protected void forParty(QuestEnv env, int from, int to, Consumer<QuestEnv> action) {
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
			int step = qs.getQuestVars().getQuestVars();
			if (step >= from && step <= to)
				action.accept(new QuestEnv(env.getVisibleObject(), member, questId));
		}
	}

	protected boolean countDefender(QuestEnv env, int step, int start, int boss) {
		int end = start + 50;
		Npc npc = (Npc) env.getVisibleObject();
		if (step < start || step >= end || !claim(npc))
			return false;
		boolean last = step + 1 == end;
		if (last && spawnNearby(boss, npc, 10) == null)
			return false;
		setTemporaryStep(env, step + 1);
		// The last kill synchronizes lagging members before the boss fight.
		forParty(env, start, end - 1, peer -> {
			int current = peer.getPlayer().getQuestStateList().getQuestState(questId).getQuestVars().getQuestVars();
			setTemporaryStep(peer, last ? end : current + 1);
		});
		return true;
	}

	protected boolean defeatOrissan(QuestEnv env, int step, boolean saveSharedStep) {
		if (!claim((Npc) env.getVisibleObject()))
			return false;
		setTemporaryStep(env, step + 1);
		forParty(env, step, step, peer -> {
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
