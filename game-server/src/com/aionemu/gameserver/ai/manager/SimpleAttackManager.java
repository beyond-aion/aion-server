package com.aionemu.gameserver.ai.manager;

import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.AiLogCategory;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.NpcTimer;
import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.ai.handler.TargetEventHandler;
import com.aionemu.gameserver.controllers.attack.AggroTarget;
import com.aionemu.gameserver.model.animations.AttackAnimation;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.services.NpcMotionService;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * @author ATracer
 */
public class SimpleAttackManager {

	/** A target behind an obstacle is given up after this long without a successful step of the NPC. */
	private static final long NO_PROGRESS_GIVE_UP_MILLIS = 10_000;
	/** ...and only if the NPC's own last attack is also more than this many seconds ago. */
	private static final int NO_ATTACK_GIVE_UP_SECONDS = 10;

	public static void performAttack(NpcAI npcAI) {
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, AiLogCategory.ATTACK, "performAttack");
		}
		attackAction(npcAI);
	}

	public static boolean isTargetInAttackRange(Npc npc) {
		VisibleObject target = npc.getChaseTarget();
		if (!(target instanceof Creature))
			return false;
		return PositionUtil.isInAttackRange(npc, (Creature) target, npc.getGameStats().getAttackRange().getCurrent() / 1000f);
	}

	/**
	 * Range check without the tolerance for a moving attacker. The navigation stops the NPC at the exact range, so the arrival check must
	 * use the range that the attack check uses once the NPC stands (otherwise the NPC counts as arrived, stops, fails the attack check
	 * and starts again every tick).
	 */
	public static boolean isTargetInStandingAttackRange(Npc npc) {
		VisibleObject target = npc.getChaseTarget();
		if (!(target instanceof Creature))
			return false;
		return PositionUtil.isInRange(npc, (Creature) target, npc.getGameStats().getAttackRange().getCurrent() / 1000f, false);
	}

	/**
	 * Whether the NPC can attack its target from where it stands: the target is in the standing attack range and nothing blocks the line
	 * between them. A target in range behind an obstacle cannot be attacked, so the NPC has to keep walking.
	 * The target is the enemy the NPC fights ({@link Npc#getChaseTarget()}), not necessarily the shown target.
	 */
	public static boolean canAttackTargetFromHere(Npc npc) {
		return isTargetInStandingAttackRange(npc) && npc.getChaseTarget() instanceof Creature target && npc.getMoveController().canSeeChaseTarget(target);
	}

	protected static void attackAction(final NpcAI npcAI) {
		if (!npcAI.isInState(AIState.FIGHT) || !npcAI.getOwner().isSpawned()) {
			return;
		}
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, AiLogCategory.ATTACK, "attackAction");
		}
		Npc npc = npcAI.getOwner();
		Creature mostHated = npc.getAggroList().getTarget(AggroTarget.MOST_HATED);
		if (mostHated != null && !mostHated.equals(npc.getChaseTarget())) {
			npcAI.onCreatureEvent(AIEventType.TARGET_CHANGED, mostHated);
		} else if (!(npc.getChaseTarget() instanceof Creature target) || target.isDead()) {
			npcAI.giveUpInvalidTarget();
		} else if (!npc.canSee(target)) {
			npc.getController().abortCast();
			npcAI.onGeneralEvent(AIEventType.TARGET_TOOFAR);
		} else if (!isTargetInAttackRange(npc)) {
			npcAI.onGeneralEvent(AIEventType.TARGET_TOOFAR);
		} else if (!GeoService.getInstance().canSee(npc, target)) { // delete geo check when we've implemented a pathfinding system
			if (npc.getMoveController().navigationApplies()) {
				// in range but behind an obstacle: the navigation walks the NPC to a point it can attack from
				npcAI.onGeneralEvent(AIEventType.TARGET_TOOFAR);
				return;
			}
			if ((System.currentTimeMillis() - npc.getMoveController().getLastMoveUpdate()) > NO_PROGRESS_GIVE_UP_MILLIS
				&& npc.getGameStats().getLastAttackTimeDelta() > NO_ATTACK_GIVE_UP_SECONDS) {
				npcAI.giveUpTarget(); // path: no progress behind an obstacle
			} else {
				npcAI.onGeneralEvent(AIEventType.ATTACK_COMPLETE);
			}
		} else {
			if (npc.isSpawned() && !npc.isDeadOrDoomed() && npc.canAttack()) {
				if (npc.canRotate())
					npc.getPosition().setH(PositionUtil.getHeadingTowards(npc, target));
				if (npc.getTarget() != target)
					npc.setTarget(target); // the shown target changes only right before the attack that needs it
				int animation = NpcMotionService.chooseAutoAttackAnimation(npc);
				int hitTime = NpcMotionService.calculateAutoAttackHitTime(npc, target, animation);
				npc.getController().attackTarget(target, hitTime, AttackAnimation.getById(animation), true);
				holdUntilAttackAnimationEnds(npcAI);
			}
			npcAI.onGeneralEvent(AIEventType.ATTACK_COMPLETE);
		}
	}

	/**
	 * The end of the attack motion sets the time of the next attack decision, so the NPC does not
	 * attack again before its auto attack animation is over, but it is not held: a running step goes on and the chase is not blocked (only a skill cast blocks movement).
	 * Then it checks at once whether its target is still in reach.
	 */
	private static void holdUntilAttackAnimationEnds(NpcAI npcAI) {
		Npc npc = npcAI.getOwner();
		long now = System.currentTimeMillis();
		long animationEnd = now + NpcMotionService.calculateAutoAttackRecoveryMillis(npc);
		npc.getGameStats().setAutoAttackAnimationEnd(Math.max(npc.getGameStats().getAutoAttackAnimationEnd(), animationEnd));
		npcAI.getWorkQueue().schedule(NpcTimer.CHASE_AFTER_ATTACK, animationEnd, () -> chaseAfterAttackAnimation(npcAI));
	}

	/** After the attack animation: a target that left the attack range is chased now, not only at the next attack. */
	private static void chaseAfterAttackAnimation(NpcAI npcAI) {
		Npc npc = npcAI.getOwner();
		if (!npcAI.isInState(AIState.FIGHT) || !npc.isSpawned() || npc.isDead() || npc.getGameStats().getAnimationEnd() > System.currentTimeMillis())
			return;
		if (npc.getChaseTarget() instanceof Creature target && !target.isDead() && !npcAI.isDestinationReached())
			TargetEventHandler.onTargetTooFar(npcAI);
	}
}
