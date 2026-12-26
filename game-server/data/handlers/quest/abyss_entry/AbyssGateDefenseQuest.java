package quest.abyss_entry;

import static com.aionemu.gameserver.model.DialogAction.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;

import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.manager.WalkManager;
import com.aionemu.gameserver.controllers.observer.DeathObserver;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.EmotionType;
import com.aionemu.gameserver.model.PlayerClass;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.model.templates.spawns.SpawnTemplate;
import com.aionemu.gameserver.model.templates.walker.RouteStep;
import com.aionemu.gameserver.network.aion.serverpackets.SM_EMOTION;
import com.aionemu.gameserver.questEngine.handlers.AbstractQuestHandler;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.questEngine.model.QuestState;
import com.aionemu.gameserver.questEngine.model.QuestStatus;
import com.aionemu.gameserver.services.QuestService;
import com.aionemu.gameserver.services.instance.InstanceService;
import com.aionemu.gameserver.spawnengine.SpawnEngine;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.ThreadPoolManager;

/**
 * Missions in which the player protects an ally, who destroys the abyss gate, against five waves of Balaur.<br>
 * The defense only fails if the ally dies or the player leaves. The player's own death doesn't end it.
 *
 * @author Birthright
 */
public abstract class AbyssGateDefenseQuest extends AbstractQuestHandler {

	protected static final int STEP_READY = 2, STEP_DEFENSE = 3, STEP_GATE_DESTROYED = 4;

	private static final int CRUSADER = 213575, DRACONUTE_SCOUT = 213576, CHANDALA_MAGE = 213577, CHANDALA_SCALEGUARD = 213578,
		CHANDALA_FANGBLADE = 213579;
	private static final Wave[] WAVES = {
		new Wave(60, new Attacker(CRUSADER, 'B'), new Attacker(CRUSADER, 'C')),
		new Wave(60, new Attacker(CHANDALA_SCALEGUARD, 'B'), new Attacker(CRUSADER, 'C')),
		new Wave(60, new Attacker(DRACONUTE_SCOUT, 'A'), new Attacker(CHANDALA_SCALEGUARD, 'B')),
		new Wave(45, new Attacker(CHANDALA_MAGE, 'A'), new Attacker(CRUSADER, 'B')),
		new Wave(15, new Attacker(CHANDALA_FANGBLADE, 'B'), new Attacker(CHANDALA_MAGE, 'A'), new Attacker(CHANDALA_SCALEGUARD, 'B')) };
	private static final int DEFENSE_SECONDS = 240;

	private final int gateMapId, allyNpcId, gateDestroyedMovieId;
	private final Map<Integer, Defense> defenses = new ConcurrentHashMap<>(); // by the object ID of the defending player

	protected AbyssGateDefenseQuest(int questId, int gateMapId, int allyNpcId, int gateDestroyedMovieId) {
		super(questId);
		this.gateMapId = gateMapId;
		this.allyNpcId = allyNpcId;
		this.gateDestroyedMovieId = gateDestroyedMovieId;
	}

	@Override
	public void register() {
		qe.registerOnQuestCompleted(questId);
		qe.registerOnLevelChanged(questId);
		qe.registerOnLogin(questId);
		qe.registerOnLogOut(questId);
		qe.registerOnEnterWorld(questId);
		qe.registerQuestNpc(allyNpcId).addOnTalkEvent(questId);
	}

	/** Aethertechs get their own texts and reward group, as they know more about the weapon the Balaur are using. */
	protected static boolean isAethertech(Player player) {
		return player.getPlayerClass() == PlayerClass.RIDER;
	}

	protected boolean startDefense(QuestEnv env) {
		Player player = env.getPlayer();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs.getQuestVarById(0) != STEP_READY || !(env.getVisibleObject() instanceof Npc ally) || !QuestService.questTimerStart(env, DEFENSE_SECONDS))
			return closeDialogWindow(env);
		Defense defense = new Defense(player, ally);
		Defense previous = defenses.put(player.getObjectId(), defense);
		if (previous != null)
			previous.stop();
		qs.setTemporaryQuestVar(STEP_DEFENSE);
		updateQuestStatus(env);
		defense.start();
		return closeDialogWindow(env);
	}

	@Override
	public boolean onEnterWorldEvent(QuestEnv env) {
		return env.getPlayer().getWorldId() != gateMapId && onLeaveGate(env);
	}

	@Override
	public boolean onLogOutEvent(QuestEnv env) {
		boolean isDefending = defenses.containsKey(env.getPlayer().getObjectId());
		boolean handled = onLeaveGate(env);
		if (isDefending)
			InstanceService.moveToExitPoint(env.getPlayer());
		return handled;
	}

	@Override
	public void onLoginEvent(QuestEnv env) {
		onLeaveGate(env);
	}

	private boolean onLeaveGate(QuestEnv env) {
		Player player = env.getPlayer();
		Defense defense = defenses.remove(player.getObjectId());
		if (defense != null)
			defense.stop();
		QuestState qs = player.getQuestStateList().getQuestState(questId);
		if (qs == null || qs.getStatus() != QuestStatus.START)
			return false;
		switch (qs.getQuestVarById(0)) {
			case STEP_DEFENSE -> {
				QuestService.questTimerEnd(env);
				qs.setQuestVar(STEP_READY);
				updateQuestStatus(env);
				return true;
			}
			case STEP_GATE_DESTROYED -> {
				return changeQuestStep(env, STEP_GATE_DESTROYED, STEP_GATE_DESTROYED, true);
			}
		}
		return false;
	}

	private void onAllyDied(Defense defense) {
		if (!defenses.remove(defense.player.getObjectId(), defense))
			return;
		defense.stop();
		QuestEnv env = new QuestEnv(null, defense.player, questId);
		QuestService.questTimerEnd(env);
		InstanceService.moveToExitPoint(defense.player); // the step is reset when leaving
		SpawnEngine.spawnObject(defense.ally.getSpawn(), defense.ally.getInstanceId()); // for the next try, if the instance still exists
	}

	private void onGateDestroyed(Defense defense) {
		if (!defenses.remove(defense.player.getObjectId(), defense))
			return;
		defense.stop();
		QuestEnv env = new QuestEnv(null, defense.player, questId);
		QuestService.questTimerEnd(env);
		QuestState qs = defense.player.getQuestStateList().getQuestState(questId);
		if (qs == null || qs.getStatus() != QuestStatus.START || qs.getQuestVarById(0) != STEP_DEFENSE)
			return;
		qs.setQuestVar(STEP_GATE_DESTROYED);
		updateQuestStatus(env);
		playQuestMovie(env, gateDestroyedMovieId);
	}

	private record Attacker(int npcId, char route) {
	}

	private record Wave(int secondsUntilNext, Attacker... attackers) {
	}

	private class Defense {

		private final Player player;
		private final Npc ally;
		private final DeathObserver allyObserver = new DeathObserver(killer -> onAllyDied(this));
		private final List<Npc> attackers = new ArrayList<>();
		private Future<?> nextWave;
		private boolean stopped;

		private Defense(Player player, Npc ally) {
			this.player = player;
			this.ally = ally;
		}

		private void start() {
			ally.getObserveController().addObserver(allyObserver);
			spawnWave(0);
		}

		private synchronized void spawnWave(int index) {
			if (stopped)
				return;
			for (Attacker attacker : WAVES[index].attackers)
				attackers.add(spawnAttacker(attacker));
			nextWave = ThreadPoolManager.getInstance().schedule(() -> {
				if (index + 1 < WAVES.length)
					spawnWave(index + 1);
				else
					onGateDestroyed(this);
			}, WAVES[index].secondsUntilNext * 1000L);
		}

		private Npc spawnAttacker(Attacker attacker) {
			String routeId = "ABYSS_GATE_DEFENSE_" + attacker.route;
			RouteStep start = DataManager.WALKER_DATA.getWalkerTemplate(routeId).getRouteSteps().get(0);
			SpawnTemplate template = SpawnEngine.newSingleTimeSpawn(gateMapId, attacker.npcId, start.getX(), start.getY(), start.getZ(), (byte) 94, ally,
				"nidalber_balaur");
			template.setWalkerId(routeId);
			Npc npc = (Npc) SpawnEngine.spawnObject(template, ally.getInstanceId());
			WalkManager.startWalking((NpcAI) npc.getAi());
			npc.setState(CreatureState.ACTIVE, true);
			PacketSendUtility.broadcastPacket(npc, new SM_EMOTION(npc, EmotionType.CHANGE_SPEED, 0, npc.getObjectId()));
			return npc;
		}

		private synchronized void stop() {
			stopped = true;
			if (nextWave != null)
				nextWave.cancel(false);
			ally.getObserveController().removeObserver(allyObserver);
			attackers.forEach(npc -> npc.getController().deleteIfAliveOrCancelRespawn());
			attackers.clear();
		}
	}
}
