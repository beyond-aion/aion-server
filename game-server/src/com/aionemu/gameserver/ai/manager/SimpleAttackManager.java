package com.aionemu.gameserver.ai.manager;

import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.event.AIEventType;
import com.aionemu.gameserver.controllers.attack.AggroTarget;
import com.aionemu.gameserver.model.animations.AttackAnimation;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.services.NpcMotionService;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * @author ATracer
 */
public class SimpleAttackManager {

	public static void performAttack(NpcAI npcAI, int delay) {
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, "performAttack");
		}
		if (npcAI.getOwner().getGameStats().isNextAttackScheduled()) {
			if (npcAI.isLogging()) {
				AILogger.info(npcAI, "Attack already scheduled");
			}
			scheduleCheckedAttackAction(npcAI, delay);
			return;
		}

		npcAI.getOwner().getGameStats().setNextAttackTime(System.currentTimeMillis() + delay);
		if (delay > 0) {
			ThreadPoolManager.getInstance().schedule(() -> attackAction(npcAI), delay);
		} else {
			attackAction(npcAI);
		}
	}

	private static void scheduleCheckedAttackAction(NpcAI npcAI, int delay) {
		if (delay < 2000) {
			delay = 2000;
		}
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, "Scheduling checked attack " + delay);
		}
		ThreadPoolManager.getInstance().schedule(new SimpleCheckedAttackAction(npcAI), delay);
	}

	public static boolean isTargetInAttackRange(Npc npc) {
		VisibleObject target = npc.getTarget();
		if (!(target instanceof Creature))
			return false;
		return PositionUtil.isInAttackRange(npc, (Creature) target, npc.getGameStats().getAttackRange().getCurrent() / 1000f);
	}

	protected static void attackAction(final NpcAI npcAI) {
		if (!npcAI.isInState(AIState.FIGHT)) {
			return;
		}
		if (npcAI.isLogging()) {
			AILogger.info(npcAI, "attackAction");
		}
		Npc npc = npcAI.getOwner();
		Creature mostHated = npc.getAggroList().getTarget(AggroTarget.MOST_HATED);
		if (mostHated != null && !mostHated.equals(npc.getTarget())) {
			npcAI.onCreatureEvent(AIEventType.TARGET_CHANGED, mostHated);
		} else if (!(npc.getTarget() instanceof Creature target) || target.isDead()) {
			npcAI.onGeneralEvent(AIEventType.TARGET_GIVEUP);
		} else if (!npc.canSee(target)) {
			npc.getController().abortCast();
			npcAI.onGeneralEvent(AIEventType.TARGET_TOOFAR);
		} else if (!isTargetInAttackRange(npc)) {
			npcAI.onGeneralEvent(AIEventType.TARGET_TOOFAR);
		} else if (!GeoService.getInstance().canSee(npc, target)) { // delete geo check when we've implemented a pathfinding system
			npc.getController().cancelCurrentSkill(null);
			if (((System.currentTimeMillis() - npc.getMoveController().getLastMoveUpdate()) > 15000)
				&& npc.getGameStats().getLastAttackedTimeDelta() > 15) {
				npcAI.onGeneralEvent(AIEventType.TARGET_GIVEUP);
			} else {
				npcAI.onGeneralEvent(AIEventType.ATTACK_COMPLETE);
			}
		} else {
			if (npc.isSpawned() && !npc.isDeadOrDoomed() && npc.canAttack()) {
				npc.getPosition().setH(PositionUtil.getHeadingTowards(npc, target));
				int animation = NpcMotionService.chooseAutoAttackAnimation(npc);
				int hitTime = NpcMotionService.calculateAutoAttackHitTime(npc, target, animation);
				npc.getController().attackTarget(target, hitTime, AttackAnimation.getById(animation), true);
				npc.getGameStats().setAnimationEndTime(System.currentTimeMillis() + NpcMotionService.calculateAutoAttackRecoveryMillis(npc));
			}
			npcAI.onGeneralEvent(AIEventType.ATTACK_COMPLETE);
		}
	}

	private final static class SimpleCheckedAttackAction implements Runnable {

		private NpcAI npcAI;

		SimpleCheckedAttackAction(NpcAI npcAI) {
			this.npcAI = npcAI;
		}

		@Override
		public void run() {
			if (!npcAI.getOwner().getGameStats().isNextAttackScheduled()) {
				attackAction(npcAI);
			} else {
				if (npcAI.isLogging()) {
					AILogger.info(npcAI, "Scheduled checked attacked confirmed");
				}
			}
			npcAI = null;
		}

	}

}
