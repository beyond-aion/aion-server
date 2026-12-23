package com.aionemu.gameserver.controllers.attack;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.SummonedObject;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.skillengine.effect.AbnormalState;
import com.aionemu.gameserver.skillengine.model.HopType;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.utils.stats.StatFunctions;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * @author ATracer, KKnD
 */
public class AggroList {

	protected final Creature owner;
	private final ConcurrentHashMap<Integer, AggroInfo> aggroList = new ConcurrentHashMap<>();
	private Future<?> hateReductionTask;

	public AggroList(Creature owner) {
		this.owner = owner;
	}

	/**
	 * Only add damage from enemies. (Verify this includes summons, traps, pets, and excludes fall damage.)
	 */
	public void addDamage(Creature attacker, int damage, boolean notifyAttack, HopType hopType) {
		addDamage(attacker, damage, notifyAttack, hopType, false);
	}

	public void addDamage(Creature attacker, int damage, boolean notifyAttack, HopType hopType, boolean fromSkill) {
		if (!isAware(attacker))
			return;
		boolean ignoringAggro = isIgnoringAggroWhileReturning();
		// If the incoming damage is higher than the rest life it will decreased to the rest life
		if (damage >= owner.getLifeStats().getCurrentHp()) {
			damage = owner.getLifeStats().getCurrentHp();
		} else if (hateReductionTask == null && !ignoringAggro) {
			startHateReductionTask();
		}
		if (ignoringAggro) {
			// the damage still counts for the reward of a kill, but it wakes nothing: no hate and no attack event
			aggroList.computeIfAbsent(attacker.getObjectId(), _ -> new AggroInfo(attacker)).addDamage(damage);
			return;
		}
		int hate = 0;
		if (hopType == HopType.DAMAGE && damage > 0 && (notifyAttack || fromSkill)) {
			// damage caused by auto attacks and skills with HopType.DAMAGE is multiplied by 10 (+2 for skill hits) and added as hate
			hate = StatFunctions.calculateHate(attacker, fromSkill ? damage * 10 + 2 : damage * 10);
		}
		addDamageAndHate(attacker, damage, hate);
	}

	/**
	 * Hate that is received without dealing damage
	 */
	public void addHate(Creature creature, int hate) {
		if (isIgnoringAggroWhileReturning())
			return;
		if (shouldAddHateToMaster(creature))
			creature = creature.getMaster();
		if (!isAware(creature))
			return;
		if (hate < 0 && !aggroList.containsKey(creature.getObjectId()))
			return;
		addDamageAndHate(creature, 0, hate);
	}

	private void addDamageAndHate(Creature creature, int damage, int hate) {
		AggroInfo ai = aggroList.computeIfAbsent(creature.getObjectId(), _ -> new AggroInfo(creature));
		boolean isNewInAggroList = ai.getHate() == 0;
		ai.addDamage(damage);
		ai.addHate(hate);
		if (hate > 0 && owner instanceof Npc npc)
			npc.getGameStats().renewLastHateTime();
		owner.getController().onAddHate(creature, isNewInAggroList);
	}

	/**
	 * A NPC on its way home gets no hate at all: no skill or assist hate and no hate entry that would wake it up later. Damage is still booked, so a
	 * kill on the way home is rewarded; see {@link #addDamage}.
	 */
	private boolean isIgnoringAggroWhileReturning() {
		return owner.getAi() instanceof NpcAI npcAI && npcAI.isIgnoringAggroWhileReturning();
	}

	private boolean shouldAddHateToMaster(Creature creature) {
		// ice sheet, threatening wave, etc. generate hate for their master. taunting spirit does not!
		return creature instanceof SummonedObject<?> summonedObject && !isTauntingSpirit(summonedObject);
	}

	private boolean isTauntingSpirit(SummonedObject<?> npc) {
		return switch (npc.getNpcId()) {
			case 833403, 833404, 833478, 833479, 833480, 833481 -> true; // spawned by Summon Vexing Energy
			default -> false;
		};
	}

	/**
	 * @return player with most damage, if no other creatures like NPCs dealt more damage
	 */
	public Player getMostPlayerDamage() {
		// Use final damage list to get pet damage as well.
		DamageInfo<Creature> mostDamage = getFinalDamageList().getMostDamage();
		return mostDamage != null && mostDamage.getAttacker() instanceof Player player ? player : null;
	}

	public void stopHating(VisibleObject creature) {
		AggroInfo aggroInfo = aggroList.get(creature.getObjectId());
		if (aggroInfo != null)
			aggroInfo.setHate(0);
	}

	/**
	 * Remove creature from aggro list and transfer its damages to the master
	 */
	public void remove(Creature creature) {
		remove(creature, true);
	}

	public void remove(Creature creature, boolean transferDamagesToMaster) {
		AggroInfo aggroInfo = aggroList.remove(creature.getObjectId());
		if (transferDamagesToMaster && aggroInfo != null)
			transferDamagesToMaster(aggroInfo);
	}

	private void transferDamagesToMaster(AggroInfo aggroInfo) {
		Creature master = aggroInfo.getAttacker().getMaster();
		if (master.equals(aggroInfo.getAttacker()) || !isAware(master))
			return;
		aggroList.compute(master.getObjectId(), (_, masterAggroInfo) -> {
			if (masterAggroInfo == null) {
				masterAggroInfo = new AggroInfo(master);
				masterAggroInfo.setHate(1);
			}
			masterAggroInfo.addDamage(aggroInfo.getDamage(), aggroInfo.getFirstDamageTime());
			return masterAggroInfo;
		});
	}

	public void clear() {
		synchronized (this) {
			if (hateReductionTask != null) {
				hateReductionTask.cancel(true);
				hateReductionTask = null;
			}
		}
		aggroList.clear();
	}

	public boolean isHating(Creature creature) {
		AggroInfo aggroInfo = aggroList.get(creature.getObjectId());
		return aggroInfo != null && aggroInfo.getHate() > 0;
	}

	public int getHate(Creature creature) {
		AggroInfo aggroInfo = aggroList.get(creature.getObjectId());
		return aggroInfo != null ? aggroInfo.getHate() : 0;
	}

	public Stream<AggroInfo> stream() {
		return aggroList.values().stream();
	}

	/**
	 * @return a living creature with no obstacle between it and the owner
	 */
	public Creature getTarget(AggroTarget targetType) {
		return getTarget(targetType, Integer.MAX_VALUE);
	}

	/**
	 * @return a living creature that is within the given range with no obstacle between it and the owner
	 */
	public Creature getTarget(AggroTarget targetType, float range) {
		return switch (targetType) {
			case RANDOM -> Rnd.get(streamValidTargetInfo(range).map(AggroInfo::getAttacker).toList());
			case RANDOM_EXCEPT_CURRENT_TARGET -> Rnd.get(streamValidTargetInfo(range).map(AggroInfo::getAttacker).filter(c -> !c.equals(owner.getTarget())).toList());
			case MOST_HATED -> getHatedTarget(range, 1);
			case SECOND_MOST_HATED -> getHatedTarget(range, 2);
			case THIRD_MOST_HATED -> getHatedTarget(range, 3);
		};
	}

	/**
	 * The creature of the given rank by hate (1 is the most hated) among the creatures that are valid targets, except for the sight check. They are
	 * sorted by hate descending, with ties in their map order, and the sight check runs in that order until the rank-th visible creature is found.
	 * With fewer visible creatures the last visible one is returned.
	 */
	private Creature getHatedTarget(float range, int rank) {
		List<AggroInfo> candidates = stream().filter(ai -> isValidTargetCandidate(ai, range)).toList();
		int count = candidates.size();
		// Hate is read once, so the sort works on fixed values while the hate changes concurrently.
		int[] hates = new int[count];
		Integer[] order = new Integer[count];
		for (int i = 0; i < count; i++) {
			hates[i] = candidates.get(i).getHate();
			order[i] = i;
		}
		Arrays.sort(order, (a, b) -> Integer.compare(hates[b], hates[a]));
		Creature target = null;
		int visible = 0;
		for (int index : order) {
			if (hates[index] <= 0)
				continue; // zeroed by a concurrent hate change after the candidate filter
			Creature attacker = candidates.get(index).getAttacker();
			if (GeoService.getInstance().canSee(owner, attacker)) {
				target = attacker;
				if (++visible == rank) {
					break;
				}
			}
		}
		return target;
	}

	/**
	 * @return living creatures that are within the given range with no obstacle between them and the owner
	 */
	public Stream<Creature> streamValidTargets(float range) {
		return streamValidTargetInfo(range).map(AggroInfo::getAttacker);
	}

	private Stream<AggroInfo> streamValidTargetInfo(float range) {
		return stream().filter(ai -> isValidTargetCandidate(ai, range)).filter(ai -> GeoService.getInstance().canSee(owner, ai.getAttacker()));
	}

	/**
	 * The cheap checks of a valid target. The sight check of {@link #streamValidTargetInfo} comes after them.
	 */
	private boolean isValidTargetCandidate(AggroInfo ai, float range) {
		return ai.getHate() > 0 && !ai.getAttacker().isDeadOrDoomed() && owner.getKnownList().sees(ai.getAttacker())
			&& PositionUtil.isInRange(owner, ai.getAttacker(), range, false);
	}

	/**
	 * Damages of summons and summoned objects are added to those of their masters.
	 * 
	 * @return list of DamageInfo with npc and player damages
	 */
	public DamageList getFinalDamageList() {
		return new DamageList(aggroList.values(), owner);
	}

	protected boolean isAware(Creature creature) {
		return creature != null && owner.getKnownList().knows(creature) && !owner.getEffectController().isAbnormalSet(AbnormalState.SANCTUARY)
			&& (aggroList.containsKey(creature.getObjectId()) || creature.isEnemy(owner) || DataManager.TRIBE_RELATIONS_DATA.isHostileRelation(owner.getTribe(), creature.getTribe()));
	}

	private void startHateReductionTask() {
		synchronized (this) {
			if (hateReductionTask == null) {
				hateReductionTask = ThreadPoolManager.getInstance().scheduleAtFixedRate(() -> {
					for (AggroInfo info : aggroList.values()) {
						if (info.getLastInteractionTime() != 0 && System.currentTimeMillis() - info.getLastInteractionTime() > 5000){
							info.reduceHate();
						}
					}
				}, 10000, 10000); // every 10 sec reduce hate of not attacking creatures
			}
		}
	}
}
