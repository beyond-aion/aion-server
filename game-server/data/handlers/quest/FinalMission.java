package quest;

import static com.aionemu.gameserver.model.DialogAction.*;

import com.aionemu.gameserver.model.animations.TeleportAnimation;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.CustomPlayerState;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.questEngine.handlers.QuestMovie;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.services.instance.InstanceService;
import com.aionemu.gameserver.services.teleport.TeleportService;
import com.aionemu.gameserver.world.WorldMapType;

/** The original Karamatis and Ataxiar campaigns have two endings, unlike the later level 50 missions. */
public abstract class FinalMission extends AbyssCampaign {

	private static final int PORTAL = 700551;
	private static final int ARTIFACT = 700552;
	private static final int LEPHAR = 205118;

	private final boolean elyos;
	private final int mentor;
	private final int guide;
	private final int governor;
	private final int instance;
	private final int flight;
	private final int boss;
	private final int movie;
	private final int choiceStep;

	protected FinalMission(int questId) {
		super(questId);
		elyos = questId == 1099;
		mentor = elyos ? 790001 : 203550;
		guide = elyos ? 205119 : 205020;
		governor = elyos ? 203700 : 204052;
		instance = (elyos ? WorldMapType.IDAB_PRO_L3 : WorldMapType.IDAB_PRO_D3).getId();
		flight = elyos ? 74001 : 75001;
		boss = elyos ? 215400 : 798346;
		movie = elyos ? 429 : 430;
		choiceStep = elyos ? 54 : 53;
	}

	@Override
	public void register() {
		qe.registerOnLevelChanged(questId);
		qe.registerOnQuestCompleted(questId);
		qe.registerOnLogin(questId);
		qe.registerOnFlightPathEnd(questId);
		qe.registerOnEnterWorld(questId);
		qe.registerOnDie(questId);
		for (int npc : new int[] { mentor, guide, PORTAL, LEPHAR, governor })
			qe.registerQuestNpc(npc).addOnTalkEvent(questId);
		if (elyos)
			qe.registerQuestNpc(ARTIFACT).addOnTalkEvent(questId);
		else
			qe.registerQuestNpc(boss).addOnAttackEvent(questId);
		for (int npc = boss - 4; npc <= boss; npc++)
			qe.registerQuestNpc(npc).addOnKillEvent(questId);
	}

	@Override
	public void onLevelChangedEvent(Player player) {
		defaultOnLevelChangedEvent(player, questId - 1);
	}

	@Override
	public void onQuestCompletedEvent(QuestEnv env) {
		if (env.getQuestId() == questId - 1)
			defaultOnQuestCompletedEvent(env, questId - 1);
	}

	@Override
	public boolean onDialogEvent(QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs == null || !qs.isActive())
			return false;
		int npc = env.getTargetId();
		int action = env.getDialogActionId();
		if (qs.getStatus() == QuestStatus.REWARD)
			return npc == governor && onRewardDialog(env, qs);
		int step = qs.getQuestVars().getQuestVars();
		if (npc == mentor && step == 0) {
			if (action == QUEST_SELECT)
				return sendQuestDialog(env, 1011);
			if (action != SETPRO1)
				return false;
			for (var item : workItems)
				giveQuestItem(env, item.getItemId(), item.getCount());
			changeQuestStep(env, 0, 1);
			if (elyos)
				TeleportService.teleportTo(player, 400010000, 2246, 2186, 2191.424f, (byte) 30, TeleportAnimation.FADE_OUT_BEAM);
			return closeDialogWindow(env);
		}
		if (npc == PORTAL && step == 1 && action == USE_OBJECT) {
			var world = InstanceService.getNextAvailableInstance(instance, player);
			if (elyos)
				TeleportService.teleportTo(player, world, 53.68f, 177f, 229.046f, (byte) 5, TeleportAnimation.FADE_OUT_BEAM);
			else
				TeleportService.teleportTo(player, world, 52, 174, 229, (byte) 5, TeleportAnimation.FADE_OUT_BEAM);
			return true;
		}
		if (player.getWorldId() != instance)
			return false;
		if (npc == guide && step == 1) {
			if (action == QUEST_SELECT)
				return sendQuestDialog(env, 1352);
			if (action != SETPRO2)
				return false;
			return startFlight(env, 99, flight, elyos ? 18563 : 18567, elyos ? 18565 : 18569);
		}
		if (elyos && npc == ARTIFACT && step == 53 && action == USE_OBJECT) {
			return revealLephar(env);
		}
		if (npc != LEPHAR || player.isInCustomState(CustomPlayerState.WATCHING_CUTSCENE))
			return false;
		// A viewer already watching another movie receives no end event. Lephar only appears after this encounter.
		if (step == choiceStep - 1 && (action == QUEST_SELECT || action == USE_OBJECT)) {
			setTemporaryStep(env, choiceStep);
			step = choiceStep;
		}
		if (step != choiceStep)
			return false;
		if (action == QUEST_SELECT || action == USE_OBJECT)
			return sendQuestDialog(env, elyos ? 2716 : 2375);
		int firstChoice = elyos ? SETPRO6 : SETPRO5;
		if (action != firstChoice && action != firstChoice + 1)
			return false;
		qs.chooseReward(action - firstChoice);
		changeQuestStep(env, step, step, true);
		if (elyos)
			TeleportService.teleportTo(player, 110010000, 1312, 1512, 568.107f, (byte) 119, TeleportAnimation.FADE_OUT_BEAM);
		else
			TeleportService.teleportTo(player, 120010000, 1658, 1400, 194.66542f, (byte) 15, TeleportAnimation.FADE_OUT_BEAM);
		return closeDialogWindow(env);
	}

	private boolean onRewardDialog(QuestEnv env, QuestState qs) {
		int branch = qs.getBranch();
		if (branch != 1 && branch != 2)
			return false;
		if (env.getDialogActionId() == QUEST_SELECT || env.getDialogActionId() == USE_OBJECT) {
			if (elyos)
				return sendQuestDialog(env, branch == 1 ? 3057 : 3398);
			return sendQuestDialog(env, branch == 1 ? 2716 : 3057);
		}
		qs.setRewardGroup(branch - 1);
		return sendQuestEndDialog(env);
	}

	@Override
	public boolean onFlightPathEndEvent(QuestEnv env, int teleportId) {
		QuestState qs = env.getPlayer().getQuestStateList().getQuestState(questId);
		if (teleportId != flight || qs == null || qs.getStatus() != QuestStatus.START || qs.getQuestVars().getQuestVars() != 99)
			return false;
		setTemporaryStep(env, 2);
		return true;
	}

	@Override
	public boolean onKillEvent(QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (player.getWorldId() != instance || qs == null || qs.getStatus() != QuestStatus.START)
			return false;
		int step = qs.getQuestVars().getQuestVars();
		if (env.getTargetId() != boss)
			return countDefender(env, step, 2, boss);
		if (step != 52)
			return false;
		return elyos ? defeatOrissan(env, 52, true) : revealLephar(env);
	}

	@Override
	public boolean onAttackEvent(QuestEnv env) {
		Npc npc = (Npc) env.getVisibleObject();
		if (npc.isDead() || npc.getLifeStats().getHpPercentage() > 30)
			return false;
		Player player = npc.getTarget() instanceof Player target ? target : env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		return player.getWorldId() == instance && qs != null && qs.getStatus() == QuestStatus.START && qs.getQuestVars().getQuestVars() == 52
			&& revealLephar(new QuestEnv(npc, player, questId));
	}

	private boolean revealLephar(QuestEnv env) {
		Player player = env.getPlayer();
		Npc npc = (Npc) env.getVisibleObject();
		if (player.isDead() || !claim(npc))
			return false;
		QuestMovie.playWithGroup(env, movie);
		if (!npc.isDead()) {
			npc.setTarget(null);
			npc.getController().die(player);
		}
		if (elyos)
			spawn(LEPHAR, player, 302, 291, 207, (byte) 0);
		else
			spawnNearby(LEPHAR, player, 0);
		return true;
	}

	@Override
	public void onMovieEndEvent(QuestEnv env, int movieId) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (movieId == movie && player.getWorldId() == instance && qs != null && qs.getStatus() == QuestStatus.START
			&& qs.getQuestVars().getQuestVars() == choiceStep - 1)
			setTemporaryStep(env, choiceStep);
	}

	@Override
	public void onLoginEvent(QuestEnv env) {
		super.onLoginEvent(env);
		resetInstanceProgress(env);
	}

	@Override
	public boolean onEnterWorldEvent(QuestEnv env) {
		return env.getPlayer().getWorldId() != instance && resetInstanceProgress(env);
	}

	/** Dying ends the attempt: the player is revived at the bind point, leaving the instance resets the step. */
	@Override
	public boolean onDieEvent(QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (player.getWorldId() != instance || qs == null || qs.getStatus() != QuestStatus.START || qs.getQuestVars().getQuestVars() == 0)
			return false;
		TeleportService.moveToBindLocation(player);
		return true;
	}

	private boolean resetInstanceProgress(QuestEnv env) {
		QuestState qs = env.getPlayer().getQuestStateList().getQuestState(questId);
		if (qs == null || qs.getStatus() != QuestStatus.START || qs.getQuestVars().getQuestVars() <= 1)
			return false;
		qs.setQuestVar(1);
		updateQuestStatus(env);
		return true;
	}
}
