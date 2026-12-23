package com.aionemu.gameserver.controllers;

import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.NpcTimer;
import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.ai.handler.ShoutEventHandler;
import com.aionemu.gameserver.ai.poll.AIQuestion;
import com.aionemu.gameserver.controllers.attack.AttackStatus;
import com.aionemu.gameserver.controllers.attack.DamageInfo;
import com.aionemu.gameserver.controllers.attack.TeamDamageList;
import com.aionemu.gameserver.custom.pvpmap.PvpMapHandler;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.instance.handlers.InstanceHandler;
import com.aionemu.gameserver.model.animations.ObjectDeleteAnimation;
import com.aionemu.gameserver.model.drop.DropItem;
import com.aionemu.gameserver.model.gameobjects.*;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.player.Rates;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.model.skill.NpcSkillEntry;
import com.aionemu.gameserver.model.team.TemporaryPlayerTeam;
import com.aionemu.gameserver.model.team.common.service.PlayerTeamDistributionService;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ATTACK_STATUS.LOG;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ATTACK_STATUS.TYPE;
import com.aionemu.gameserver.network.aion.serverpackets.SM_LOOKATOBJECT;
import com.aionemu.gameserver.network.aion.serverpackets.SM_PET;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.questEngine.QuestEngine;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.services.DialogService;
import com.aionemu.gameserver.services.RespawnService;
import com.aionemu.gameserver.services.abyss.AbyssPointsService;
import com.aionemu.gameserver.services.drop.DropRegistrationService;
import com.aionemu.gameserver.services.drop.DropService;
import com.aionemu.gameserver.services.event.EventService;
import com.aionemu.gameserver.services.instance.InstanceScaler;
import com.aionemu.gameserver.skillengine.effect.AbnormalState;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.skillengine.model.HopType;
import com.aionemu.gameserver.skillengine.model.Skill;
import com.aionemu.gameserver.skillengine.model.SkillTemplate;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.stats.StatFunctions;
import com.aionemu.gameserver.world.World;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * This class is for controlling Npc's
 * 
 * @author -Nemesiss-, ATracer (2009-09-29), Sarynth, Wakizashi
 */
public class NpcController extends CreatureController<Npc> {

	private static final Logger log = LoggerFactory.getLogger(NpcController.class);

	@Override
	public void see(VisibleObject object) {
		super.see(object);
		if (object instanceof Creature creature) {
			getOwner().getAi().onCreatureEvent(AIEventType.CREATURE_SEE, creature);
		}
	}

	@Override
	public void notSee(VisibleObject object, ObjectDeleteAnimation animation) {
		if (object instanceof Creature creature) {
			getOwner().getAi().onCreatureEvent(AIEventType.CREATURE_NOT_SEE, creature);
		}
		super.notSee(object, animation);
	}

	@Override
	public void onTargetChanged(VisibleObject oldTarget, VisibleObject newTarget) {
		handleTargetChanged(oldTarget, newTarget, null, false, false);
	}

	/** Shows the target of a skill without making it the enemy the NPC fights, for hostile skills aimed at a creature other than the main enemy. */
	public void showSkillTarget(VisibleObject skillTarget) {
		VisibleObject oldTarget = getOwner().getTarget();
		if (oldTarget != skillTarget && getOwner().compareAndSetTarget(oldTarget, skillTarget))
			handleTargetChanged(oldTarget, skillTarget, null, false, true);
	}

	@Override
	protected void clearTargetWhenNotSeen(VisibleObject target) {
		// Keep the shown-target clear tied to the target that is no longer seen; a combat target chosen meanwhile is left alone.
		if (getOwner().compareAndSetTarget(target, null))
			onCastTargetLost(target, target instanceof Creature creature ? creature : null);
	}

	/** Handles a cast target loss without clearing a newer combat target chosen independently of the shown target. */
	public void onCastTargetLost(VisibleObject oldTarget, Creature lostTarget) {
		if (getOwner().getTarget() == null) {
			handleTargetChanged(oldTarget, null, lostTarget, true, false);
			if (getOwner().getCombatTarget() != lostTarget && getOwner().getAi() instanceof NpcAI npcAI)
				npcAI.releaseAttackSlotIf(lostTarget);
		}
	}

	private void handleTargetChanged(VisibleObject oldTarget, VisibleObject newTarget, Creature lostTarget, boolean castTargetLoss, boolean keepCombatTarget) {
		Creature expectedCombatTarget = castTargetLoss ? lostTarget : getOwner().getCombatTarget();
		VisibleObject expectedChaseTarget = getOwner().getChaseTarget();
		super.onTargetChanged(oldTarget, newTarget);
		// the shown target changed: keep the enemy the NPC fights, which a skill on itself or on an ally must not replace
		if (!keepCombatTarget) {
			if (newTarget == null) {
				commitShownCombatTarget(expectedCombatTarget, expectedChaseTarget, null, null);
			} else if (newTarget instanceof Creature creature && creature != getOwner() && getOwner().isEnemy(creature)) {
				commitShownCombatTarget(expectedCombatTarget, expectedChaseTarget, newTarget, creature);
			}
		}
		getOwner().clearAttackedCount();
		if (!keepCombatTarget)
			getOwner().getGameStats().renewLastChangeTargetTime();
		if (!getOwner().isDead()) {
			if (newTarget == null && getOwner().getObjectTemplate().getTalkInfo() != null) {
				getOwner().getWorkQueue().schedule(NpcTimer.THINK_AFTER_TARGET_LOSS, System.currentTimeMillis() + 750, () -> {
					// a pending give-up waits for the end of the running action and decides then
					if (getOwner().getTarget() == null && !(getOwner().getAi() instanceof NpcAI npcAI && npcAI.pendingGiveUp() != null)) {
						getOwner().getAi().think();
					}
				});
			} else if (newTarget != null && !getOwner().equals(newTarget) && getOwner().canRotate()) {
				getOwner().getPosition().setH(PositionUtil.getHeadingTowards(getOwner(), newTarget));
			}
			if (getOwner().canBroadcastTargetChange())
				PacketSendUtility.broadcastPacket(getOwner(), new SM_LOOKATOBJECT(getOwner()));
		}
	}

	/** Changes combat target only if the expected targets still match, through NpcAI's reservation commit. */
	public boolean changeCombatTarget(Creature expectedCombatTarget, VisibleObject expectedChaseTarget, VisibleObject expectedShownTarget,
		Creature enemy) {
		if (!(getOwner().getAi() instanceof NpcAI npcAI)
			|| !npcAI.commitCombatTargetChange(expectedCombatTarget, expectedChaseTarget, expectedShownTarget, enemy))
			return false;
		getOwner().clearAttackedCount();
		getOwner().getGameStats().renewLastChangeTargetTime();
		return true;
	}

	private void commitShownCombatTarget(Creature expectedCombatTarget, VisibleObject expectedChaseTarget, VisibleObject expectedShownTarget,
		Creature newTarget) {
		if (getOwner().getAi() instanceof NpcAI npcAI)
			npcAI.commitShownCombatTargetChange(expectedCombatTarget, expectedChaseTarget, expectedShownTarget, newTarget);
	}

	@Override
	public void onBeforeSpawn() {
		super.onBeforeSpawn();
		Npc owner = getOwner();

		if (owner.getSpawn().getState() > 0)
			owner.setState(owner.getSpawn().getState());
		else if (owner.getObjectTemplate().getState() > 0)
			owner.setState(owner.getObjectTemplate().getState());
		else {
			owner.setState(CreatureState.WALK_MODE);
			if (owner.getSpawn().isAerialSpawn())
				owner.setState(CreatureState.FLYING);
		}

		InstanceScaler.onBeforeSpawn(owner);
		owner.getLifeStats().setCurrentHpPercent(100);
		owner.getAi().onGeneralEvent(AIEventType.BEFORE_SPAWNED);
	}

	@Override
	public void onAfterSpawn() {
		super.onAfterSpawn();
		getOwner().getAi().onGeneralEvent(AIEventType.SPAWNED);
	}

	/**
	 * Runs the whole despawn in the work queue of the NPC and returns only after it has run, so the movement stop and the AI event belong to one action and
	 * nothing of this NPC runs in between. A despawn from inside the work queue (the NPC removes itself, or its death deletes it) runs inline.
	 * The drop is unregistered before, outside the work queue: looting deletes the corpse while it holds the lock of the drop, so the work queue must not wait
	 * for that lock.
	 */
	@Override
	public void onDespawn() {
		DropService.getInstance().unregisterDrop(getOwner());
		getOwner().getWorkQueue().runNow(this::despawnInWorkQueue);
	}

	private void despawnInWorkQueue() {
		Npc owner = getOwner();
		if (owner.getAi() instanceof NpcAI npcAI) npcAI.beginCombatTeardown();
		cancelCurrentSkill(null);
		owner.getEffectController().removeAllEffects();
		if (owner.getSpawn().hasPool() && !owner.isDead())
			owner.getSpawn().resetPoolSpot(owner.getInstanceId());
		owner.getPosition().getWorldMapInstance().getInstanceHandler().onDespawn(owner);
		owner.getAi().onGeneralEvent(AIEventType.DESPAWNED);
		getOwner().getObserveController().clear();
		owner.getMoveController().forgetSentMovement(); // a spawn after this starts with the clients' state unknown
		super.onDespawn();
	}

	/**
	 * Runs the whole death in the work queue of the NPC and returns only after it has run: the death usually comes from the thread of the damage source, but
	 * the movement stop, the AI event and the decay or instant delete must not interleave with the actions of the NPC itself. The pet of the looter loots
	 * afterwards, outside the work queue, because looting takes the lock of the drop and may delete the corpse.
	 */
	@Override
	public void onDie(Creature lastAttacker) {
		boolean[] lootByPet = { false };
		getOwner().getWorkQueue().runNow(() -> lootByPet[0] = dieInWorkQueue(lastAttacker));
		if (lootByPet[0])
			petLoot(getOwner());
	}

	/**
	 * @return True if the pet of the looter may loot the corpse now.
	 */
	private boolean dieInWorkQueue(Creature lastAttacker) {
		Npc owner = getOwner();
		if (owner.getAi() instanceof NpcAI npcAI) npcAI.beginCombatTeardown();
		if (owner.getSpawn().hasPool())
			owner.getSpawn().resetPoolSpot(owner.getInstanceId());

		if (owner.getAi().ask(AIQuestion.ALLOW_RESPAWN))
			RespawnService.scheduleRespawn(getOwner()); // schedule respawn before onDie events are fired, so handlers can cancel the respawn task if needed

		boolean allowDecay = true;
		boolean shouldLoot = true;
		try {
			allowDecay = owner.getAi().ask(AIQuestion.ALLOW_DECAY);
			shouldLoot = owner.getAi().ask(AIQuestion.REWARD_LOOT);
			if (owner.getAi().ask(AIQuestion.REWARD_AP_XP_DP_LOOT))
				doReward();
			owner.getPosition().getWorldMapInstance().getInstanceHandler().onDie(owner);
			owner.getAi().onGeneralEvent(AIEventType.DIED);
		} catch (Exception e) {
			log.error("onDie() exception for {}:", owner, e);
		}

		super.onDie(lastAttacker);

		if (allowDecay) {
			RespawnService.scheduleDecayTask(owner);
			if (getOwner().getSpawn() != null && getOwner().getSpawn().getStaticId() > 0) {
				GeoService.getInstance().despawnPlaceableObject(getOwner().getWorldId(), getOwner().getInstanceId(), getOwner().getSpawn().getStaticId());
			}
			return shouldLoot;
		}
		delete(); // instant despawn (no decay time = no loot)
		return false;
	}

	private void petLoot(Npc owner) {
		Pet lootingPet = findPetForLooting(owner);
		if (lootingPet != null && PositionUtil.isInRange(owner, lootingPet.getMaster(), 28, false)) {
			int npcObjId = owner.getObjectId();
			Set<DropItem> drops = DropRegistrationService.getInstance().getCurrentDropMap().get(npcObjId);
			if (drops != null && !drops.isEmpty()) {
				PacketSendUtility.sendPacket(lootingPet.getMaster(), SM_PET.specialFunction(PetSpecialFunction.AUTOLOOT, true, npcObjId));
				for (DropItem dropItem : drops.toArray(new DropItem[drops.size()])) // array copy since the drops get removed on retrieval
					DropService.getInstance().requestDropItem(lootingPet.getMaster(), npcObjId, dropItem.getIndex(), true);
				PacketSendUtility.sendPacket(lootingPet.getMaster(), SM_PET.specialFunction(PetSpecialFunction.AUTOLOOT, false, npcObjId));
			}
		}
	}

	private Pet findPetForLooting(Npc npc) {
		DropNpc dropNpc = DropRegistrationService.getInstance().getDropRegistrationMap().get(npc.getObjectId());
		if (dropNpc == null) // npc didn't drop anything
			return null;
		if (dropNpc.getAllowedLooters().size() != 1) // auto looting is not available in FFA loot mode
			return null;
		Player player = World.getInstance().getPlayer(dropNpc.getAllowedLooters().iterator().next());
		if (player == null) // looter got disconnected
			return null;
		Pet pet = player.getPet();
		return pet != null && pet.getCommonData().isLooting() ? pet : null;
	}

	@SuppressWarnings("lossy-conversions")
	@Override
	public void doReward() {
		super.doReward();
		TeamDamageList finalList = getOwner().getAggroList().getFinalDamageList().toTeamDamages();
		DamageInfo<AionObject> mostDamage = finalList.getMostDamage();
		AionObject winner = mostDamage == null ? null : mostDamage.getAttacker();
		if (winner == null)
			return;

		InstanceHandler instanceHandler = getOwner().getPosition().getWorldMapInstance().getInstanceHandler();
		float apMultiplier = instanceHandler.getApMultiplier();
		for (DamageInfo<AionObject> info : finalList.getCreatureOrTeamDamages()) {
			AionObject attacker = info.getAttacker();
			float percentage = info.getDamage() / (float) finalList.getTotalDamage();
			if (attacker instanceof TemporaryPlayerTeam<?> tmpPlayerTeam) {
				PlayerTeamDistributionService.doReward(tmpPlayerTeam, percentage, getOwner(), winner, finalList);
			} else if (attacker instanceof Player player) {
				if (!player.isDead()) {
					// Reward init
					long rewardXp = StatFunctions.calculateExperienceReward(player.getLevel(), getOwner());
					int rewardDp = StatFunctions.calculateDPReward(player, getOwner());
					float rewardAp = 1;

					// Dmg percent correction
					rewardXp *= percentage;
					rewardDp *= percentage;
					rewardAp *= percentage;
					rewardAp *= apMultiplier;

					boolean shouldNotifyQuestEngine = !(instanceHandler instanceof PvpMapHandler); // do not include pvp map
					if (shouldNotifyQuestEngine)
						QuestEngine.getInstance().onKill(new QuestEnv(getOwner(), player, 0));
					EventService.getInstance().onPveKill(player, getOwner());
					player.getCommonData().addExp(rewardXp, Rates.XP_HUNTING, getOwner().getObjectTemplate().getL10n());
					player.getCommonData().addDp(rewardDp);
					if (getOwner().getAi().ask(AIQuestion.REWARD_AP)) {
						int calculatedAp = StatFunctions.calculatePvEApGained(player, getOwner());
						rewardAp *= calculatedAp;
						if (rewardAp >= 1) {
							AbyssPointsService.addAp(player, getOwner(), (int) rewardAp);
						}
					}
				}
				if (attacker.equals(winner) && getOwner().getAi().ask(AIQuestion.REWARD_LOOT))
					DropRegistrationService.getInstance().registerDrop(getOwner(), player, player.getLevel(), null);
			}
		}
	}

	@Override
	public void onDialogRequest(Player player) {
		// notify npc dialog request observer
		if (!getOwner().getObjectTemplate().canInteract())
			return;
		if (!PositionUtil.isInTalkRange(player, getOwner())) {
			if (getOwner().getObjectTemplate().isDialogNpc())
				PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_DIALOG_TOO_FAR_TO_TALK());
			else
				PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_WAREHOUSE_TOO_FAR_FROM_NPC());
			return;
		}

		getOwner().getAi().onCreatureEvent(AIEventType.DIALOG_START, player);
	}

	@Override
	public void onDialogSelect(int dialogActionId, int prevDialogId, Player player, int questId, int extendedRewardIndex) {
		if (!PositionUtil.isInTalkRange(player, getOwner()))
			return;
		if (!getOwner().getAi().onDialogSelect(player, dialogActionId, questId, extendedRewardIndex)) {
			DialogService.onDialogSelect(dialogActionId, player, getOwner(), questId, extendedRewardIndex);
		}
	}

	@Override
	public void onAddHate(Creature attacker, boolean isNewInAggroList) {
		if (isNewInAggroList && attacker instanceof Player) {
			if (((Player) attacker).isInTeam()) {
				for (Player player : ((Player) attacker).getCurrentTeam().filterMembers(m -> PositionUtil.isInRange(getOwner(), m, 50)))
					QuestEngine.getInstance().onAddAggroList(new QuestEnv(getOwner(), player, 0));
			} else {
				QuestEngine.getInstance().onAddAggroList(new QuestEnv(getOwner(), (Player) attacker, 0));
			}
		}
		super.onAddHate(attacker, isNewInAggroList);
	}

	@Override
	protected void onAttack(Creature attacker, Effect effect, TYPE type, int damage, boolean notifyAttack, LOG logId, AttackStatus attackStatus,
		HopType hopType, Effect criticalProcEffect, boolean criticalHit) {
		if (getOwner().isDead() || !getOwner().isSpawned()) // a delayed hit can land after the NPC was removed
			return;
		final Creature actingCreature;

		// summon should gain its own aggro (except if despawned, for example because of a damage over time effect)
		if (attacker instanceof Summon && attacker.isSpawned())
			actingCreature = attacker;
		else
			actingCreature = attacker.getMaster();

		super.onAttack(actingCreature, effect, type, damage, notifyAttack, logId, attackStatus, hopType, criticalProcEffect, criticalHit);

		Npc npc = getOwner();
		if (npc.getAi() instanceof NpcAI npcAI)
			ShoutEventHandler.onEnemyAttack(npcAI, attacker);
		if (npc.isSpawned() && actingCreature instanceof Player)
			QuestEngine.getInstance().onAttack(new QuestEnv(npc, (Player) actingCreature, 0));
	}

	/**
	 * Every hit that lowers the HP of the NPC passes here, whichever path delivered it. An NPC hit on its way home starts its regeneration, since no fight follows
	 * that would start it at its end. A feared or confused NPC does not start it, and a dead one gets no task from the life stats.
	 */
	@Override
	protected void afterDamageApplied() {
		if (getOwner().getAi().isInState(AIState.RETURNING) && !getOwner().getEffectController().isAbnormalSet(AbnormalState.FEAR)
			&& !getOwner().getEffectController().isAbnormalSet(AbnormalState.CONFUSE))
			getOwner().getLifeStats().triggerRestoreTask();
	}

	@Override
	public void onStartMove() {
		super.onStartMove();
		getOwner().getMoveController().resetMovementObserverPosition();
		getOwner().getMoveController().startMovement();
	}

	@Override
	public void onStopMove() {
		super.onStopMove();
	}

	@Override
	public boolean useSkill(int skillId, int skillLevel) {
		SkillTemplate skillTemplate = DataManager.SKILL_DATA.getSkillTemplate(skillId);
		// A chain follower is offered only right after its starter, which has just set the shared cooldown id, so it skips that check
		NpcSkillEntry lastSkill = getOwner().getGameStats().getLastSkill();
		boolean chainFollower = lastSkill != null && lastSkill.getSkillId() == skillId && lastSkill.getChainId() > 0;
		if (chainFollower || !getOwner().isSkillDisabled(skillTemplate)) {
			getOwner().getGameStats().renewLastSkillTime();
			return super.useSkill(skillId, skillLevel);
		}
		return false;
	}

	/**
	 * Queues the cancel in the work queue of the NPC. If a cast is running at call time, only that cast is captured now and cancelled when the action runs.
	 * If nothing is casting at call time, the queued action cancels whatever cast is running when it executes, so a cast that starts in between is cancelled too.
	 */
	@Override
	public void cancelCurrentSkill(Creature lastAttacker, SM_SYSTEM_MESSAGE msg) {
		Skill casting = getOwner().getCastingSkill();
		if (casting == null)
			getOwner().getWorkQueue().run(() -> super.cancelCurrentSkill(lastAttacker, msg));
		else
			getOwner().getWorkQueue().run(() -> super.cancelCurrentSkill(casting, lastAttacker, msg));
	}

	/** Runs the cancel in the work queue of the NPC, so it is ordered with its other events. */
	@Override
	public void cancelCurrentSkill(Skill expectedSkill, Creature lastAttacker, SM_SYSTEM_MESSAGE msg) {
		getOwner().getWorkQueue().run(() -> super.cancelCurrentSkill(expectedSkill, lastAttacker, msg));
	}

	public void loseAggro(boolean restoreHp) {
		getOwner().setTarget(null);
		getOwner().getAggroList().clear();
		if (restoreHp)
			getOwner().getLifeStats().triggerRestoreTask();
	}
}
