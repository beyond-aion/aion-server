package com.aionemu.gameserver.controllers;

import static com.aionemu.gameserver.model.DialogAction.*;
import static com.aionemu.gameserver.model.items.ItemUseAnimation.*;

import java.util.*;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.GameServer;
import com.aionemu.gameserver.configs.main.CustomConfig;
import com.aionemu.gameserver.configs.main.GSConfig;
import com.aionemu.gameserver.configs.main.HTMLConfig;
import com.aionemu.gameserver.configs.main.MembershipConfig;
import com.aionemu.gameserver.controllers.attack.AttackStatus;
import com.aionemu.gameserver.controllers.attack.AttackUtil;
import com.aionemu.gameserver.controllers.attack.AutoAttackValidator;
import com.aionemu.gameserver.controllers.observer.StanceObserver;
import com.aionemu.gameserver.custom.pvpmap.PvpMapService;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.instance.handlers.InstanceHandler;
import com.aionemu.gameserver.model.EmotionType;
import com.aionemu.gameserver.model.Race;
import com.aionemu.gameserver.model.TaskId;
import com.aionemu.gameserver.model.actions.PlayerMode;
import com.aionemu.gameserver.model.animations.ActionAnimation;
import com.aionemu.gameserver.model.animations.AttackAnimation;
import com.aionemu.gameserver.model.animations.ObjectDeleteAnimation;
import com.aionemu.gameserver.model.gameobjects.*;
import com.aionemu.gameserver.model.gameobjects.player.CustomPlayerState;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.player.PrivateStore;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.model.gameobjects.state.CreatureVisualState;
import com.aionemu.gameserver.model.gameobjects.state.FlyState;
import com.aionemu.gameserver.model.house.House;
import com.aionemu.gameserver.model.stats.container.PlayerGameStats;
import com.aionemu.gameserver.model.summons.UnsummonType;
import com.aionemu.gameserver.model.team.TeamMember;
import com.aionemu.gameserver.model.team.TemporaryPlayerTeam;
import com.aionemu.gameserver.model.templates.QuestTemplate;
import com.aionemu.gameserver.model.templates.flypath.FlightPath;
import com.aionemu.gameserver.model.templates.flypath.FlyPathEntry;
import com.aionemu.gameserver.model.templates.item.actions.RideAction;
import com.aionemu.gameserver.model.templates.panels.SkillPanel;
import com.aionemu.gameserver.model.templates.zone.ZoneType;
import com.aionemu.gameserver.network.aion.serverpackets.*;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ATTACK_STATUS.LOG;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ATTACK_STATUS.TYPE;
import com.aionemu.gameserver.questEngine.QuestEngine;
import com.aionemu.gameserver.questEngine.model.QuestEnv;
import com.aionemu.gameserver.restrictions.PlayerRestrictions;
import com.aionemu.gameserver.services.*;
import com.aionemu.gameserver.services.RecallService.CancelReason;
import com.aionemu.gameserver.services.conquerorAndProtectorSystem.ConquerorAndProtectorService;
import com.aionemu.gameserver.services.drop.DropService;
import com.aionemu.gameserver.services.instance.InstanceService;
import com.aionemu.gameserver.services.player.PlayerReviveService;
import com.aionemu.gameserver.services.reward.StarterKitService;
import com.aionemu.gameserver.services.summons.SummonsService;
import com.aionemu.gameserver.skillengine.SkillEngine;
import com.aionemu.gameserver.skillengine.effect.EffectTemplate;
import com.aionemu.gameserver.skillengine.effect.RebirthEffect;
import com.aionemu.gameserver.skillengine.model.CastTargetType;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.skillengine.model.HopType;
import com.aionemu.gameserver.skillengine.model.Skill;
import com.aionemu.gameserver.skillengine.model.Skill.SkillMethod;
import com.aionemu.gameserver.skillengine.model.SkillTemplate;
import com.aionemu.gameserver.skillengine.properties.FirstTargetAttribute;
import com.aionemu.gameserver.skillengine.task.AbstractInteractionTask;
import com.aionemu.gameserver.taskmanager.tasks.PlayerMoveTaskManager;
import com.aionemu.gameserver.taskmanager.tasks.TeamMoveUpdater;
import com.aionemu.gameserver.taskmanager.tasks.TeamStatUpdater;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.utils.audit.AuditLogger;
import com.aionemu.gameserver.world.MapRegion;
import com.aionemu.gameserver.world.WorldMapType;
import com.aionemu.gameserver.world.WorldType;
import com.aionemu.gameserver.world.geo.GeoService;
import com.aionemu.gameserver.world.zone.DrowningService;
import com.aionemu.gameserver.world.zone.ZoneInstance;

/**
 * This class is for controlling players.
 * 
 * @author -Nemesiss-, ATracer, xavier, Sarynth, RotO, xTz, KID, Sippolo
 */
public class PlayerController extends CreatureController<Player> {

	private static final Logger log = LoggerFactory.getLogger(PlayerController.class);
	private static final int PROTECTION_TIME = 60000;
	private final AutoAttackValidator autoAttackValidator = new AutoAttackValidator();
	private static final float MAX_FLIGHT_LANDING_DISTANCE = 5;
	private static final int FLIGHT_LANDING_TIME_TOLERANCE = 1000;
	private long lastAttackMillis = 0;
	private long lastAttackedMillis = 0;
	private StanceObserver stanceObserver;
	private volatile long deathWindowMillis;
	private volatile long selfReviveExpiryMillis;
	private boolean forcedDeath;
	private final Set<House> registeredHouses = new HashSet<>();

	@Override
	public void see(VisibleObject object) {
		super.see(object);
		if (object instanceof Creature creature) {
			if (creature instanceof Npc npc) {
				PacketSendUtility.sendPacket(getOwner(), new SM_NPC_INFO(npc, getOwner()));
				if (npc.getWaypointMotion() != 0)
					PacketSendUtility.sendPacket(getOwner(), new SM_SHOW_NPC_MOTION(npc.getObjectId(), SM_SHOW_NPC_MOTION.MotionType.MOVE, npc.getWaypointMotion()));
				if (npc instanceof SummonedHouseNpc houseNpc)
					sendHouseScriptsIfButler(houseNpc);
				if (npc instanceof Kisk) {
					if (getOwner().getRace() == ((Kisk) npc).getOwnerRace())
						PacketSendUtility.sendPacket(getOwner(), new SM_KISK_UPDATE((Kisk) npc));
				} else {
					QuestEngine.getInstance().onAtDistance(new QuestEnv(npc, getOwner(), 0));
				}
				DropService.getInstance().see(getOwner(), npc);
			} else if (creature instanceof Player player) {
				sendPlayerInfoPackets(player);
			} else if (creature instanceof Summon) {
				PacketSendUtility.sendPacket(getOwner(), new SM_NPC_INFO((Summon) creature, getOwner()));
			}
			if (!creature.getEffectController().isEmpty())
				PacketSendUtility.sendPacket(getOwner(), new SM_ABNORMAL_EFFECT(creature));
		} else if (object instanceof Gatherable || object instanceof StaticObject) {
			PacketSendUtility.sendPacket(getOwner(), new SM_GATHERABLE_INFO(object));
		} else if (object instanceof Pet pet) {
			PacketSendUtility.sendPacket(getOwner(), SM_PET.spawned(pet));
			if (pet.getMaster().isInFlyingState())
				PacketSendUtility.sendPacket(getOwner(), new SM_PET_EMOTE(pet, PetEmote.FLY_START));
		} else if (object instanceof House house) {
			seeHouse(house);
		} else if (object instanceof HouseObject) {
			PacketSendUtility.sendPacket(getOwner(), new SM_HOUSE_OBJECT((HouseObject<?>) object));
		}
	}

	private void seeHouse(House house) {
		synchronized (registeredHouses) {
			if (getOwner().isSpawned() && house.isInSameInstance(getOwner()))
				registerHouse(house);
		}
	}

	public void registerHouse(House house) {
		Player player = getOwner();
		synchronized (registeredHouses) {
			if (!registeredHouses.add(house))
				return;
			if (house.isStudio()) // a studio is announced with its building info, to visitors as well
				PacketSendUtility.sendPacket(player, new SM_HOUSE_UPDATE(house));
			else
				PacketSendUtility.sendPacket(player, new SM_HOUSE_RENDER(house));
		}
	}

	/**
	 * The script list follows the butler's spawn packet, and only the butler of an owned house hands it out.
	 */
	private void sendHouseScriptsIfButler(SummonedHouseNpc houseNpc) {
		House house = houseNpc.getCreator();
		if (house.getOwnerId() != 0 && houseNpc.getNpcId() == house.getLand().getManagerNpcId())
			house.sendScripts(getOwner());
	}

	private void sendPlayerInfoPackets(Player player) {
		PacketSendUtility.sendPacket(getOwner(), new SM_PLAYER_INFO(player, !player.equals(getOwner()) && getOwner().isAggroIconTo(player)));
		PacketSendUtility.sendPacket(getOwner(), SM_MOTION.playerMotions(player));
		if (player.isInPlayerMode(PlayerMode.RIDE))
			PacketSendUtility.sendPacket(getOwner(), new SM_EMOTION(player, EmotionType.RIDE, 0, player.ride.getNpcId()));
		if (player.getController().isUnderStance())
			PacketSendUtility.sendPacket(getOwner(), new SM_PLAYER_STANCE(player, 1));
	}

	@Override
	public void notSee(VisibleObject object, ObjectDeleteAnimation animation) {
		super.notSee(object, animation);
		if (object instanceof House house) {
			synchronized (registeredHouses) {
				if (registeredHouses.remove(house) && getOwner().isSpawned() && !house.isStudio())
					PacketSendUtility.sendPacket(getOwner(), new SM_DELETE_HOUSE(house.getAddress().getId()));
			}
			return;
		}
		if (!getOwner().isSpawned()) // player is teleporting, no need to send deletion packets
			return;
		if (object instanceof Pet) {
			PacketSendUtility.sendPacket(getOwner(), SM_PET.dismissed(object.getObjectId()));
		} else if (object instanceof HouseObject) {
			PacketSendUtility.sendPacket(getOwner(), new SM_DELETE_HOUSE_OBJECT(object.getObjectId()));
		} else if (object instanceof Npc && ((Npc) object).isFlag()) {
			PacketSendUtility.sendPacket(getOwner(), new SM_DELETE(object, ObjectDeleteAnimation.DELAYED));
		} else {
			PacketSendUtility.sendPacket(getOwner(), new SM_DELETE(object, animation));
		}
	}

	@Override
	public void onTargetChanged(VisibleObject oldTarget, VisibleObject newTarget) {
		super.onTargetChanged(oldTarget, newTarget);
		PacketSendUtility.sendPacket(getOwner(), new SM_TARGET_SELECTED(newTarget));
		PacketSendUtility.broadcastToSightedPlayers(getOwner(), new SM_TARGET_UPDATE(getOwner()));
	}

	@Override
	public void onHideEnd() {
		Pet pet = getOwner().getPet();
		if (pet != null && !PositionUtil.isInRange(getOwner(), pet, 3)) // client sends pet position only every 50m...
			pet.getPosition().setXYZH(getOwner().getX(), getOwner().getY(), getOwner().getZ(), getOwner().getHeading());
		super.onHideEnd();
	}

	public void updateNearbyQuests() {
		Map<Integer, Integer> nearbyQuestList = new HashMap<>();
		for (int questId : getOwner().getPosition().getMapRegion().getParent().getQuestIds()) {
			if (QuestService.checkStartConditions(getOwner(), questId, false, 2, false, false, false))
				nearbyQuestList.put(questId, QuestService.getLevelRequirementDiff(questId, getOwner().getCommonData().getLevel()));
		}
		PacketSendUtility.sendPacket(getOwner(), new SM_NEARBY_QUESTS(nearbyQuestList));
	}

	public void updateRepeatableQuests() {
		List<Integer> reapeatQuestList = new ArrayList<>();
		for (int questId : getOwner().getPosition().getMapRegion().getParent().getQuestIds()) {
			QuestTemplate template = DataManager.QUEST_DATA.getQuestById(questId);
			if (!template.isTimeBased())
				continue;
			if (QuestService.checkStartConditions(getOwner(), questId, false))
				reapeatQuestList.add(questId);
		}
		if (reapeatQuestList.size() > 0)
			PacketSendUtility.sendPacket(getOwner(), new SM_QUEST_REPEAT(reapeatQuestList));
	}

	@Override
	public void onEnterZone(ZoneInstance zone) {
		Player player = getOwner();
		if (player.isInPlayerMode(PlayerMode.RIDE) && !RideAction.isInRideZone(player))
			player.unsetPlayerMode(PlayerMode.RIDE);
		ConquerorAndProtectorService.getInstance().onEnterZone(player, zone);
		InstanceService.onEnterZone(player, zone);
		QuestEngine.getInstance().onEnterZone(new QuestEnv(null, player, 0), zone);
	}

	@Override
	public void onLeaveZone(ZoneInstance zone) {
		Player player = getOwner();
		ConquerorAndProtectorService.getInstance().onLeaveZone(player, zone);
		InstanceService.onLeaveZone(player, zone);
		QuestEngine.getInstance().onLeaveZone(new QuestEnv(null, player, 0), zone);
	}

	/**
	 * Called when leaving a fly zone (like citadel of verteron) or a fly map (like the abyss).
	 */
	public void onLeaveFlyArea() {
		Player player = getOwner();
		if (player.isUsingFlightTransporterOrWindstream()) // path flight follows its own route and is not limited by flight areas
			return;
		player.getLifeStats().triggerFpReduce();
		if (player.isInGlidingState()) {
			player.getFlyController().onMove();
		} else if (player.isInFlyingState() && !player.isInCustomState(CustomPlayerState.FREE_FLY_MODE)) {
			player.getFlyController().endFly(true);
			if (player.isSpawned() && !player.isInsideZoneType(ZoneType.FLY)) // not spawned means leaving by teleporter
				AuditLogger.log(player, "left fly zone in fly state at " + player.getPosition());
		}
	}

	public void onEnterFlyArea() {
		getOwner().getLifeStats().triggerFpReduce();
	}

	/**
	 * Should only be triggered from one place (life stats)
	 */
	// TODO [AT] move
	public void onEnterWorld() {
		if (getOwner().getPosition().getWorldMapInstance().getParent().isExceptBuff()) {
			if (!PvpMapService.getInstance().isOnPvPMap(getOwner()))
				getOwner().getEffectController().removeAllEffects();
		}

		for (Effect ef : getOwner().getEffectController().getAbnormalEffects()) {
			if (ef.isDeityAvatar()) {
				// remove abyss transformation if worldtype != abyss && worldtype != balaurea && worldType != panesterra
				if (getOwner().getWorldType() != WorldType.ABYSS && getOwner().getWorldType() != WorldType.BALAUREA
					&& getOwner().getWorldType() != WorldType.PANESTERRA || getOwner().isInInstance()) {
					ef.endEffect();
				}
			}
		}
	}

	@Override
	public void onDie(Creature lastAttacker) {
		Player player = getOwner();
		player.getHotspot().cancel();
		player.getController().cancelCurrentSkill(null);
		RecallService.getInstance().cancel(player, CancelReason.CANCELLED);
		setRebirthReviveInfo();
		Creature master = lastAttacker.getMaster();

		if (DuelService.getInstance().isDueling(player)) {
			boolean killedByOpponent = player.isDueling(master);
			DuelService.getInstance().loseDuel(player);
			if (killedByOpponent) {
				if (player.getLifeStats().getHpPercentage() <= 33)
					player.getLifeStats().setCurrentHpPercent(33);
				if (player.getLifeStats().getMpPercentage() <= 33)
					player.getLifeStats().setCurrentMpPercent(33);
				if (master.getLifeStats().getHpPercentage() <= 33)
					master.getLifeStats().setCurrentHpPercent(33);
				if (master.getLifeStats().getMpPercentage() <= 33)
					master.getLifeStats().setCurrentMpPercent(33);
				return;
			}
		}

		deathWindowMillis = System.currentTimeMillis() + PlayerReviveService.getDeathWindowDelayMillis(player);
		selfReviveExpiryMillis = 0; // set by the death window
		// a delayed teleport is executed on client confirmation; death during the animation cancels it
		cancelTask(TaskId.TELEPORT);

		// Release summon
		Summon summon = player.getSummon();
		if (summon != null)
			SummonsService.release(summon, UnsummonType.MASTER_DEATH);

		// setIsFlyingBeforeDead for PlayerReviveService
		if (player.isInState(CreatureState.FLYING))
			player.setIsFlyingBeforeDeath(true);

		// ride
		player.setPlayerMode(PlayerMode.RIDE, null);
		player.unsetState(CreatureState.RESTING);
		player.unsetState(CreatureState.FLOATING_CORPSE);

		// unset flying
		player.unsetState(CreatureState.FLYING);
		player.unsetState(CreatureState.GLIDING);
		player.unsetFlyState(FlyState.FLYING);
		player.unsetFlyState(FlyState.GLIDING);

		// Effects removed with super.onDie()
		super.onDie(lastAttacker);

		// retail dismisses the pet on death and does not resummon it on revival
		Pet pet = player.getPet();
		if (pet != null && !CustomConfig.KEEP_PET_ON_DEATH)
			pet.getController().delete();

		InstanceHandler instanceHandler = player.getWorldMapInstance().getInstanceHandler();
		onDieInWorld(lastAttacker, master, instanceHandler);

		// after the death handlers, which can revive the player or schedule a revive
		if (forcedDeath && !instanceHandler.showResurrectionOptionsAfterForcedDeath()) {
			PlayerReviveService.scheduleForcedDeathRevive(player);
		} else if (player.isDead() && !hasTask(TaskId.TELEPORT)) {
			showResurrectionOptions();
			PlayerReviveService.scheduleResurrectionTimeout(player);
		}
	}

	/**
	 * A lethal fall shows no resurrection options, except in instances that ask for them: the player is revived within a second in the instance, at an
	 * active kisk or at the bind point. A revive already scheduled on death, like the one of PvP zones, is kept.
	 */
	public void dieFromFall() {
		forcedDeath = true;
		try {
			die(TYPE.FALL_DAMAGE, LOG.REGULAR, getOwner());
		} finally {
			forcedDeath = false;
		}
	}

	private void onDieInWorld(Creature lastAttacker, Creature master, InstanceHandler instanceHandler) {
		Player player = getOwner();
		if (instanceHandler.onDie(player, lastAttacker))
			return;

		MapRegion mapRegion = player.getPosition().getMapRegion();
		if (mapRegion != null && mapRegion.onDie(lastAttacker, player))
			return;

		doReward();

		if (master instanceof Npc || master.equals(player)) {
			if (player.getLevel() > 4 && !player.getEffectController().hasAbnormalEffect(Effect::isNoDeathPenalty))
				player.getCommonData().calculateExpLoss();
		}

		QuestEngine.getInstance().onDie(new QuestEnv(null, player, 0));
	}

	private void setRebirthReviveInfo() {
		Player player = getOwner();
		// Store the effect info.
		List<Effect> effects = player.getEffectController().getAbnormalEffects();
		for (Effect effect : effects) {
			for (EffectTemplate template : effect.getEffectTemplates()) {
				if (template.getEffectId() == 160 && template instanceof RebirthEffect) {
					player.setRebirthEffect((RebirthEffect) template);
					return;
				}
			}
		}
		player.setRebirthEffect(null);
	}

	@Override
	public void onDespawn() {
		if (getOwner().isLooting())
			DropService.getInstance().closeDropList(getOwner(), getOwner().getLootingNpcOid());
		synchronized (registeredHouses) {
			registeredHouses.clear();
		}
		super.onDespawn();
	}

	/**
	 * @return Milliseconds until the client shows the death window, negative once it does.
	 */
	public long getMillisUntilDeathWindow() {
		return deathWindowMillis - System.currentTimeMillis();
	}

	/**
	 * @return True if the client no longer offers the self-resurrection by a skill or an item, which it does for 5 minutes after showing them.
	 */
	public boolean isSelfReviveExpired() {
		return System.currentTimeMillis() > selfReviveExpiryMillis;
	}

	public void showResurrectionOptions() {
		if (PlayerReviveService.isLimitedToBindRevive(getOwner()))
			PacketSendUtility.sendPacket(getOwner(), SM_SYSTEM_MESSAGE.STR_ABYSS_RESURRECT());
		PacketSendUtility.sendPacket(getOwner(), new SM_DIE(getOwner()));
		selfReviveExpiryMillis = Math.max(deathWindowMillis, System.currentTimeMillis()) + 5 * 60 * 1000;
	}

	private boolean isInvader(Player player) {
		if (player.getRace().equals(Race.ASMODIANS)) {
			return player.getWorldId() == 210060000;
		} else {
			return player.getWorldId() == 220050000;
		}
	}

	@Override
	public void doReward() {
		PvpService.getInstance().doReward(getOwner());
	}

	@Override
	public void onBeforeSpawn() {
		super.onBeforeSpawn();
		if (!getOwner().isDead()) {
			if (getOwner().getIsFlyingBeforeDeath())
				getOwner().unsetState(CreatureState.FLOATING_CORPSE);
			else if (getOwner().isInState(CreatureState.DEAD))
				getOwner().unsetState(CreatureState.DEAD);
			getOwner().setState(CreatureState.ACTIVE);
		}
		getOwner().setHitTimeBoost(0, 0);
		getOwner().setNextAttackUse(0);
		autoAttackValidator.reset();
		if (getOwner().getPanesterraFaction() != null && !WorldMapType.isPanesterraMap(getOwner().getWorldId()))
			getOwner().setPanesterraFaction(null);
	}

	/**
	 * Handles an auto attack the client announced.
	 *
	 * @param reportedAnimation
	 *          The number of the attack animation the client says it played, 0 if unknown
	 * @param attackDelayModified
	 *          True if the client flagged an attack delay changed in its memory
	 */
	public void attackTarget(Creature target, int time, int reportedAnimation, boolean attackDelayModified) {
		attackTarget(target, time, reportedAnimation, attackDelayModified, false);
	}

	private void attackTarget(Creature target, int time, int reportedAnimation, boolean attackDelayModified, boolean skipChecks) {
		PlayerGameStats gameStats = getOwner().getGameStats();
		if (!skipChecks) { // all of these police what the client asked for, an attack the server itself orders (like a confused player does) skips them
			if (!PlayerRestrictions.canAttack(getOwner(), target))
				return;

			// client allows attacking from +0.̅9 meters further away
			float attackRange = 1 + gameStats.getAttackRange().getCurrent() / 1000f;
			// client can send CM_ATTACK before in range (even before sending CM_MOVE). we only allow it on first hit to minimize exploit potential
			if (!target.getAggroList().isHating(getOwner()))
				attackRange += PositionUtil.calculateMaxCoveredDistance(getOwner(), 100);
			if (!PositionUtil.isInAttackRange(getOwner(), target, attackRange)) {
				PacketSendUtility.sendPacket(getOwner(), SM_ATTACK_RESPONSE.TARGET_TOO_FAR_AWAY(gameStats.getAttackCounter()));
				return;
			}

			if (!GeoService.getInstance().canSee(getOwner(), target)) {
				PacketSendUtility.sendPacket(getOwner(), SM_ATTACK_RESPONSE.STOP_OBSTACLE_IN_THE_WAY(gameStats.getAttackCounter()));
				return;
			}
		}

		if (!skipChecks && !autoAttackValidator.isAllowed(getOwner(), target))
			return;
		enterCombat(true);

		int hitTime = time;
		if (!skipChecks) {
			autoAttackValidator.checkAttackDelayFlag(getOwner(), attackDelayModified);
			hitTime = autoAttackValidator.validateHitTime(getOwner(), target, time, reportedAnimation);
		}
		// clients animate the attack from SM_ATTACK, so it must name the animation whose hit point the reported time belongs to
		super.attackTarget(target, hitTime, null, AttackAnimation.getById(reportedAnimation), true);
	}

	@Override
	public void attackTarget(Creature target, int time, boolean skipChecks) {
		attackTarget(target, time, 0, false, skipChecks);
	}

	@Override
	protected void onAttack(Creature attacker, Effect effect, TYPE type, int damage, boolean notifyAttack, LOG logId, AttackStatus attackStatus,
		HopType hopType, Effect criticalProcEffect, boolean criticalHit) {
		if (getOwner().isDead() || !getOwner().isSpawned())
			return;

		// avoid killing players after duel. Asked from the attacker's side, like the attack itself, so summons use their master's position
		if (!getOwner().equals(attacker) && attacker.getMaster() instanceof Player && !attacker.isEnemy(getOwner()))
			return;

		// item use is cancelled by lost HP or MP (PlayerLifeStats), not by misses or hits a shield absorbed
		super.onAttack(attacker, effect, type, damage, notifyAttack, logId, attackStatus, hopType, criticalProcEffect, criticalHit);

		if (attacker instanceof Npc)
			QuestEngine.getInstance().onAttack(new QuestEnv(attacker, getOwner(), 0));

		enterCombat(false);
		getOwner().blockQuitting();
	}

	public void useSkill(SkillTemplate template, CastTargetType targetType, int targetObjectId, float x, float y, float z, int clientHitTime,
		int skillLevel) {
		Player player = getOwner();
		FirstTargetAttribute firstTargetAttribute = template.getProperties() == null ? null : template.getProperties().getFirstTarget();
		if ((targetType == CastTargetType.POINT && firstTargetAttribute != FirstTargetAttribute.POINT)
			|| (targetType == CastTargetType.PARTY_MEMBER_OUT_OF_SIGHT
				&& (firstTargetAttribute != FirstTargetAttribute.TARGET_MYPARTY_NONVISIBLE || !template.hasRecallInstant()))) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_SKILL_TARGET_IS_NOT_VALID());
			return;
		}
		VisibleObject firstTarget = targetType == CastTargetType.PARTY_MEMBER_OUT_OF_SIGHT ? findGroupMember(targetObjectId) : player.getTarget();
		Skill skill = null;
		if (player.getSkillList().isSkillPresent(template.getSkillId())) {
			// the client asks for the level in its skill panel, which may be lower than the learned one but not higher
			if (skillLevel <= 0 || skillLevel > player.getSkillList().getSkillLevel(template.getSkillId())) {
				PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_SKILL_NOT_LEARNED(template.getL10n()));
				return;
			}
			skill = SkillEngine.getInstance().getSkillFor(player, template, firstTarget, skillLevel);
		} else if (player.isTransformed()) {
			SkillPanel panel = DataManager.PANEL_SKILL_DATA.getSkillPanel(player.getTransformModel().getPanelId());
			if (panel != null && panel.canUseSkill(template.getSkillId(), skillLevel)) {
				skill = SkillEngine.getInstance().getSkillFor(player, template, firstTarget, skillLevel);
			}
		}

		if (skill != null) {
			if (!PlayerRestrictions.canUseSkill(player, skill))
				return;

			skill.setTargetType(targetType, x, y, z);
			skill.setClientHitTime(clientHitTime);
			skill.useSkill();
		}
	}

	/**
	 * @return the member of the owner's group with the given object id, or null if there is none
	 */
	private Player findGroupMember(int objectId) {
		TemporaryPlayerTeam<?> group = getOwner().getCurrentGroup();
		TeamMember<Player> member = group == null ? null : group.getMember(objectId);
		return member == null ? null : member.getObject();
	}

	@Override
	public void onStartMove() {
		super.onStartMove();
		PlayerMoveTaskManager.getInstance().addPlayer(getOwner());
		cancelUseItem();
		DrowningService.checkDrowning(getOwner());
	}

	/**
	 * Called for every move packet of the client, a turn in place too.
	 */
	public void cancelCastOnMove() {
		Skill castingSkill = getOwner().getCastingSkill();
		if (castingSkill == null || !castingSkill.getSkillTemplate().isCastCanceledByMove())
			return;
		if (System.currentTimeMillis() - castingSkill.getCastStartTime() < Skill.MOVE_CANCEL_GRACE_MILLIS)
			return;
		cancelCurrentSkill(null);
	}

	@Override
	public void onMove() {
		super.onMove();
		if (getOwner().isInTeam())
			TeamMoveUpdater.getInstance().add(getOwner());
		DrowningService.checkDrowning(getOwner());
	}

	/**
	 * A stop forced by an effect, it ends the cast in any case.
	 */
	@Override
	public void onStopMove() {
		onStopMoveFromClient();
		cancelCurrentSkill(null);
	}

	public void onStopMoveFromClient() {
		super.onStopMove();
		PlayerMoveTaskManager.getInstance().removePlayer(getOwner());
		updateZone();
		DrowningService.checkDrowning(getOwner());
	}

	@Override
	protected void notifyAIOnMove() {
		if (getOwner().isUsingFlightTransporterOrWindstream())
			return;
		super.notifyAIOnMove();
	}

	@Override
	public void cancelCurrentSkill(Creature lastAttacker) {
		if (getOwner().isCasting())
			cancelCurrentSkill(lastAttacker, SM_SYSTEM_MESSAGE.STR_SKILL_CANCELED());
	}

	@Override
	public void cancelCurrentSkill(Creature lastAttacker, SM_SYSTEM_MESSAGE message) {
		Player player = getOwner();
		Skill castingSkill = player.getCastingSkill();
		if (castingSkill == null)
			return;
		castingSkill.cancelCast();
		player.setCasting(null);
		if (castingSkill.allowAnimationBoostByCastSpeed())
			player.setHitTimeBoost(Long.MAX_VALUE, castingSkill.getCastSpeedForAnimationBoostAndChargeSkills()); // yes, this is retail client behavior
		else
			player.setHitTimeBoost(0, 0);
		if (castingSkill.getSkillMethod() == SkillMethod.CAST) {
			PacketSendUtility.broadcastPacket(player, new SM_SKILL_CANCEL(player, castingSkill.getSkillTemplate().getSkillId()), true);
			if (message != null)
				PacketSendUtility.sendPacket(player, message);
		} else if (castingSkill.getSkillMethod() == SkillMethod.ITEM) {
			PacketSendUtility.sendPacket(player, SM_SYSTEM_MESSAGE.STR_ITEM_CANCELED());
			PacketSendUtility.broadcastPacket(player, new SM_ITEM_USAGE_ANIMATION(player.getObjectId(), castingSkill.getFirstTarget().getObjectId(),
				castingSkill.getItemObjectId(), castingSkill.getItemTemplate().getTemplateId(), 0, USE_CANCEL), true);
		}

		if (lastAttacker instanceof Player && !lastAttacker.equals(getOwner())) {
			PacketSendUtility.sendPacket((Player) lastAttacker, SM_SYSTEM_MESSAGE.STR_SKILL_TARGET_SKILL_CANCELED());
		}
	}

	@Override
	public void cancelUseItem() {
		getOwner().getObserveController().abortItemUseObservers(); // each observer knows its item and cancels its own task, message and animation
	}

	/**
	 * Cancels any active player action: skill cast, item use, gathering, crafting, and bind point teleport cast.
	 */
	public void cancelAllActions() {
		cancelCurrentSkill(null);
		cancelActionsExceptSkill();
	}

	/**
	 * Ends the item use, gathering or crafting and bind point teleport casts when the player's target changes, unless disabled via config.
	 */
	public void cancelActionsOnTargetChange() {
		if (!CustomConfig.CANCEL_ITEM_USE_ON_TARGET_CHANGE)
			return;
		if (getOwner().isCastingItemSkill())
			cancelCurrentSkill(null);
		cancelActionsExceptSkill();
	}

	/**
	 * Ends the spawn protection and whatever the player was busy with, except a skill cast, after he took damage or lost control over himself.
	 */
	public void interruptActionsExceptSkill() {
		Player player = getOwner();
		if (player.isProtectionActive())
			stopProtectionActiveTask();
		cancelActionsExceptSkill();
		if (player.isLooting())
			DropService.getInstance().closeDropList(player, player.getLootingNpcOid());
	}

	private void cancelActionsExceptSkill() {
		Player player = getOwner();
		cancelUseItem();
		var interactionTask = player.getInteractionTask();
		if (interactionTask != null)
			interactionTask.abort();
		player.getHotspot().cancel();
	}

	@Override
	public void onDialogSelect(int dialogActionId, int prevDialogId, Player player, int questId, int extendedRewardIndex) {
		switch (dialogActionId) {
			case BUY:
				PrivateStore store = getOwner().getStore();
				if (store != null && getOwner().getRace() == player.getRace())
					PacketSendUtility.sendPacket(player, new SM_PRIVATE_STORE(store, player));
				break;
			case QUEST_ACCEPT_1:
			case QUEST_ACCEPT_SIMPLE:
				if (!getOwner().equals(player) && PositionUtil.isInRange(getOwner(), player, 100)) { // TODO check if owner really shared
					if (!DataManager.QUEST_DATA.getQuestById(questId).isCannotShare())
						QuestService.startQuest(new QuestEnv(null, player, questId, dialogActionId));
				}
				break;
		}
	}

	public void onLevelChange(int oldLevel, int newLevel) {
		if (oldLevel == newLevel)
			return;

		Player player = getOwner();
		int minNewLevel = oldLevel < newLevel ? oldLevel + 1 : oldLevel - 1; // for skill learning and other stuff that only wants the new level(s)

		if (GSConfig.ENABLE_RATIO_LIMITATION
			&& (player.getAccount().getNumberOf(player.getRace()) == 1 || player.getAccount().getMaxPlayerLevel() == newLevel)) {
			if (oldLevel < GSConfig.RATIO_MIN_REQUIRED_LEVEL && newLevel >= GSConfig.RATIO_MIN_REQUIRED_LEVEL)
				GameServer.updateRatio(player.getRace(), 1);
			else if (oldLevel >= GSConfig.RATIO_MIN_REQUIRED_LEVEL && newLevel < GSConfig.RATIO_MIN_REQUIRED_LEVEL)
				GameServer.updateRatio(player.getRace(), -1);
		}

		player.getGameStats().updateStatsTemplate();
		player.getCommonData().updateMaxRepose();
		player.getCommonData().resetSalvationPoints();
		upgradePlayer();
		PacketSendUtility.broadcastPacket(player, new SM_ACTION_ANIMATION(player.getObjectId(), ActionAnimation.LEVEL_UP, newLevel), true);

		player.getNpcFactions().onLevelUp();
		QuestEngine.getInstance().onLevelChanged(player);
		updateNearbyQuests();
		if (HTMLConfig.ENABLE_GUIDES && player.isSpawned())
			HTMLService.sendGuideHtml(player, minNewLevel, newLevel);
		SkillLearnService.learnNewSkills(player, minNewLevel, newLevel);
		BonusPackService.getInstance().addPlayerCustomReward(player);
		FactionPackService.getInstance().addPlayerCustomReward(player);
		if (CustomConfig.ENABLE_STARTER_KIT)
			StarterKitService.getInstance().onLevelUp(player, minNewLevel, newLevel);
	}

	public void upgradePlayer() {
		Player player = getOwner();
		player.getLifeStats().synchronizeWithMaxStats();
		player.getGameStats().updateStatsVisually();

		if (player.isInTeam()) // SM_GROUP_MEMBER_INFO / SM_ALLIANCE_MEMBER_INFO task
			TeamStatUpdater.getInstance().add(player);

		if (player.isLegionMember()) // SM_LEGION_UPDATE_MEMBER
			LegionService.getInstance().updateMemberInfo(player);
	}

	public void onChangedPlayerAttributes() {
		getOwner().clearKnownlist();
		sendPlayerInfoPackets(getOwner());
		if (getOwner().getSeeState() != 0)
			PacketSendUtility.sendPacket(getOwner(), new SM_PLAYER_STATE(getOwner())); // needed to see hidden creatures again
		getOwner().getEffectController().updatePlayerEffectIcons(null);
		getOwner().updateKnownlist();
	}

	/**
	 * After entering game player char is "blinking" which means that it's in under some protection, after making an action char stops blinking. -
	 * Starts protection active - Schedules task to end protection
	 */
	public void startProtectionActiveTask() {
		if (!getOwner().isProtectionActive()) {
			getOwner().setVisualState(CreatureVisualState.BLINKING);
			PacketSendUtility.broadcastToSightedPlayers(getOwner(), new SM_PLAYER_STATE(getOwner()));
		}
		PacketSendUtility.sendPacket(getOwner(), new SM_INVINCIBLE_TIME(PROTECTION_TIME));
		PacketSendUtility.sendPacket(getOwner(), new SM_PLAYER_STATE(getOwner(), true));
		addTask(TaskId.PROTECTION_ACTIVE, ThreadPoolManager.getInstance().schedule(this::stopProtectionActiveTask, PROTECTION_TIME));
	}

	/**
	 * Stops everything the player is doing, as a cast and the cancel of one do: the current cast, gathering or crafting, the use of an item, and the
	 * protection after entering the world or reviving.
	 */
	public void cancelActions() {
		cancelCurrentSkill(null);
		AbstractInteractionTask interaction = getOwner().getInteractionTask();
		if (interaction != null && interaction.isInProgress())
			interaction.abort();
		cancelUseItem();
		if (getOwner().isProtectionActive())
			stopProtectionActiveTask();
	}

	/**
	 * Stops protection active task after first move or use skill
	 */
	public void stopProtectionActiveTask() {
		cancelTask(TaskId.PROTECTION_ACTIVE);
		Player player = getOwner();
		if (player.isSpawned()) {
			player.unsetVisualState(CreatureVisualState.BLINKING);
			PacketSendUtility.broadcastToSightedPlayers(player, new SM_PLAYER_STATE(player), true);
			PacketSendUtility.sendPacket(player, new SM_INVINCIBLE_TIME(0));
			notifyAIOnMove();
		}
	}

	/**
	 * When a flight path reaches its destination: a wind path is let go with a fall, a flight transporter is validated and landed.
	 */
	public void onFlyTeleportEnd() {
		Player player = getOwner();
		FlightPath flightPath = player.getFlightPath();
		if (player.isUsingFlightPath(FlightPath.Type.WINDSTREAM)) {
			// the last point of a wind path is a fall, not a glide, but the client immediately sends a CM_MOVE glide packet and keeps the player gliding
			player.getFlyController().leaveWindstream(false);
			return;
		}
		if (!player.isUsingFlightPath(FlightPath.Type.FLIGHT_TRANSPORTER))
			return;

		FlyPathEntry path = player.getFlightPathTemplate();
		if (path == null) {
			log.warn("Missing flypath_location in flypath_template.xml for teleport id {}, landing of {} is not validated", flightPath.getId(), player);
		} else {
			if (player.getWorldId() != path.getEndWorldId()
				|| !PositionUtil.isInRange(player, path.getEndX(), path.getEndY(), path.getEndZ(), MAX_FLIGHT_LANDING_DISTANCE)) {
				AuditLogger.log(player, "tried to land from flight path #" + path.getId() + " " + PositionUtil.getDistance(player, path.getEndX(),
					path.getEndY(), path.getEndZ()) + "m away from its end" + (player.getWorldId() == path.getEndWorldId() ? "" : " on another map"));
				return;
			}
			// Stricter than retail, which doesn't check the flight time: a landing before the flight time is over is delayed until then, so a
			// client can't arrive early. The client lands 5-10 ms after the path's sequence ends. Land right away to fall back to retail.
			long remainingTime = path.getTimeInMs() - flightPath.getElapsedTime() - FLIGHT_LANDING_TIME_TOLERANCE;
			if (remainingTime > 0) {
				AuditLogger.log(player, "tried to land from flight path #" + path.getId() + " " + remainingTime + "ms early");
				ThreadPoolManager.getInstance().schedule(() -> {
					if (player.isSpawned() && player.getFlightPath() == flightPath)
						onFlyTeleportEnd();
				}, remainingTime);
				return;
			}
		}
		player.unsetState(CreatureState.FLYING);
		player.setState(CreatureState.ACTIVE);
		updateZone();
		player.getMoveController().resetFalling();
		player.setFlightPath(null);
		QuestEngine.getInstance().onFlightPathEnd(new QuestEnv(null, player, 0), flightPath.getId());
	}

	public void startStance(int skillId) {
		stopStance();
		stanceObserver = new StanceObserver(getOwner(), skillId);
		getOwner().getObserveController().addObserver(stanceObserver);
		PacketSendUtility.broadcastPacket(getOwner(), new SM_PLAYER_STANCE(getOwner(), 1), true);
	}

	public void stopStance() {
		if (stanceObserver != null) {
			getOwner().getObserveController().removeObserver(stanceObserver);
			getOwner().getEffectController().removeEffect(stanceObserver.getStanceSkillId());
			PacketSendUtility.broadcastPacket(getOwner(), new SM_PLAYER_STANCE(getOwner(), 0), true);
			stanceObserver = null;
		}
	}

	public int getStanceSkillId() {
		return stanceObserver == null ? 0 : stanceObserver.getStanceSkillId();
	}

	public boolean isUnderStance() {
		return stanceObserver != null;
	}

	public void updateSoulSickness(int skillId) {
		Player player = getOwner();
		House house = player.getActiveHouse();
		if (house != null)
			switch (house.getHouseType()) {
				case MANSION:
				case ESTATE:
				case PALACE:
					return;
			}

		if (!player.hasPermission(MembershipConfig.DISABLE_SOULSICKNESS)) {
			int deathCount = player.getCommonData().getDeathCount();
			if (deathCount < 10) {
				deathCount++;
				player.getCommonData().setDeathCount(deathCount);
			}

			if (skillId == 0)
				skillId = 8291;
			SkillEngine.getInstance().getSkill(player, skillId, deathCount, player).useSkill();
		}
	}

	/**
	 * Player is considered in combat if he's been attacked or has attacked less or equal 10s before
	 * 
	 * @return true if the player is actively in combat
	 */
	public boolean isInCombat() {
		return System.currentTimeMillis() - getLastCombatTime() <= 10000;
	}

	/**
	 * @return The last time, when the player attacked someone or got attacked
	 */
	public long getLastCombatTime() {
		return Math.max(lastAttackedMillis, lastAttackMillis);
	}

	/**
	 * Refreshes the combat timer (see {@link #isInCombat()}) and cancels a pending summon request, which combat invalidates. An attack also blocks
	 * bind point teleports temporarily.
	 *
	 * @param attacking
	 *          True, if the player attacked someone, false if he was attacked
	 */
	public void enterCombat(boolean attacking) {
		if (attacking) {
			lastAttackMillis = System.currentTimeMillis();
			getOwner().getHotspot().blockUseForTenSeconds();
		} else {
			lastAttackedMillis = System.currentTimeMillis();
		}
		RecallService.getInstance().cancel(getOwner(), CancelReason.CANCELLED);
	}

	/**
	 * Applies the skill of a fortress shield or the field of a start area in the Abyss. Death by it is handled like a lethal fall.
	 *
	 * @see com.aionemu.gameserver.world.geo.PassByMaterialService
	 */
	public void applyAbyssDefenseSkill(Runnable applySkill) {
		forcedDeath = true;
		try {
			applySkill.run();
		} finally {
			forcedDeath = false;
		}
	}
}
