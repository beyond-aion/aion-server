package com.aionemu.gameserver.ai.manager;

import java.util.List;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.AISubState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.configs.main.AIConfig;
import com.aionemu.gameserver.configs.main.GeoDataConfig;
import com.aionemu.gameserver.configs.main.GeoDataConfig.Mode;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.geoEngine.collision.CollisionIntention;
import com.aionemu.gameserver.geoEngine.collision.IgnoreProperties;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.model.ChatType;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.model.templates.walker.RouteStep;
import com.aionemu.gameserver.model.templates.walker.WalkerRoute;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SHOW_NPC_MOTION;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SHOW_NPC_MOTION.MotionType;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.utils.PacketSendUtility;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.utils.ThreadPoolManager;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * @author ATracer
 */
public class WalkManager {

	public static byte RANDOM_WALK_GEO_FLAGS = (byte) (CollisionIntention.CANT_SEE_COLLISIONS.getId() | CollisionIntention.WALK.getId() | CollisionIntention.PHYSICAL_SEE_THROUGH.getId());
	private static final long DEPARTURE_MOTION_DELAY_MS = 1000;

	/**
	 * @return True, if the npc started walking. False if walking is disabled, not supported, or the npc is already walking.
	 */
	public static boolean startWalking(NpcAI npcAI) {
		if (!AIConfig.ACTIVE_NPC_MOVEMENT || !npcAI.getOwner().isSpawned())
			return false;
		return startRandomWalking(npcAI) || startRouteWalking(npcAI);
	}

	private static boolean startRandomWalking(NpcAI npcAI) {
		if (!npcAI.getOwner().isRandomWalker())
			return false;
		if (!npcAI.setStateIfNot(AIState.WALKING) || !npcAI.setSubStateIfNot(AISubState.WALK_RANDOM))
			return false;
		EmoteManager.emoteStartWalking(npcAI.getOwner());
		chooseNextRandomPoint(npcAI);
		return true;
	}

	private static boolean startRouteWalking(NpcAI npcAI) {
		Npc owner = npcAI.getOwner();
		if (!owner.isPathWalker())
			return false;
		if (owner.getMoveController().getWalkerRoute() == null) {
			WalkerRoute template = DataManager.WALKER_DATA.getWalkerRoute(owner.getPosition().getMapId(), owner.getSpawn().getWalkerId());
			if (template == null)
				return false;
			owner.getMoveController().setWalkerRoute(template, 0);
		}
		if (!npcAI.setStateIfNot(AIState.WALKING) || !npcAI.setSubStateIfNot(AISubState.WALK_PATH))
			return false;
		RouteStep nextStep = findNextRouteStep(owner);
		owner.getMoveController().setRouteStep(nextStep);
		if (nextStep.getMoveMotion() != 0)
			EmoteManager.applyWaypointMoveMotion(owner, nextStep.getMoveMotion());
		else
			applySpawnDefaultStance(owner);
		owner.getMoveController().moveToNextPoint();
		return true;
	}

	public static void startForcedWalking(NpcAI npcAI, float x, float y, float z) {
		npcAI.setStateIfNot(AIState.FORCED_WALKING);
		npcAI.setSubStateIfNot(AISubState.NONE);
		EmoteManager.emoteStartWalking(npcAI.getOwner());
		npcAI.getOwner().getMoveController().forcedMoveToPoint(x, y, z);
	}

	protected static RouteStep findNextRouteStep(Npc owner) {
		RouteStep currentStep = owner.getMoveController().getCurrentStep();
		RouteStep nextStep = null;
		if (currentStep.getStepIndex() != 0) {
			nextStep = findNextRouteStepAfterPause(owner, currentStep);
		} else {
			nextStep = findClosestRouteStep(owner);
		}
		return nextStep;
	}

	protected static RouteStep findClosestRouteStep(Npc owner) {
		List<RouteStep> route = owner.getMoveController().getWalkerRoute().getRouteSteps();
		RouteStep nextStep = null;
		if (owner.getWalkerGroup() != null) {
			nextStep = route.get(owner.getWalkerGroup().getGroupStep());
		} else {
			double closestDist = Double.MAX_VALUE;
			float x = owner.getX();
			float y = owner.getY();
			float z = owner.getZ();
			for (RouteStep step : route) {
				double stepDist = PositionUtil.getDistance(x, y, z, step.getX(), step.getY(), step.getZ());
				if (stepDist < closestDist) {
					closestDist = stepDist;
					nextStep = step;
				}
			}
		}
		return nextStep;
	}

	protected static RouteStep findNextRouteStepAfterPause(Npc owner, RouteStep currentStep) {
		if (PositionUtil.isInRange(owner, currentStep.getX(), currentStep.getY(), currentStep.getZ(), 1)) {
			List<RouteStep> route = owner.getMoveController().getWalkerRoute().getRouteSteps();
			if (currentStep.isLastStep())
				return route.get(0);
			else
				return route.get(currentStep.getStepIndex() + 1);
		}
		return currentStep;
	}

	public static void targetReached(final NpcAI npcAI) {
		if (npcAI.isInState(AIState.WALKING)) {
			switch (npcAI.getSubState()) {
				case WALK_PATH:
					npcAI.getOwner().updateKnownlist();
					if (npcAI.getOwner().getWalkerGroup() != null) {
						npcAI.getOwner().getWalkerGroup().targetReached(npcAI);
					} else {
						chooseNextRouteStep(npcAI);
					}
					break;
				case WALK_WAIT_GROUP:
					npcAI.setSubStateIfNot(AISubState.WALK_PATH);
					chooseNextRouteStep(npcAI);
					break;
				case WALK_RANDOM:
					chooseNextRandomPoint(npcAI);
					break;
			}
		} else if (npcAI.isInState(AIState.FORCED_WALKING)) {
			npcAI.getOwner().getMoveController().abortMove();
			npcAI.setStateIfNot(AIState.IDLE);
			npcAI.think();
		}
	}

	protected static void chooseNextRouteStep(NpcAI npcAI) {
		Npc owner = npcAI.getOwner();
		RouteStep cur = owner.getMoveController().getCurrentStep();
		int walkPause = cur.getRestTime();
		if (walkPause == 0) {
			owner.getMoveController().resetMove();
			sendArrivalPackets(owner, cur, 0);
			if (owner.getMoveController().isNextRouteStepChosen())
				departToStep(npcAI, cur, owner.getMoveController().getCurrentStep());
		} else {
			owner.getMoveController().abortMove();
			sendArrivalPackets(owner, cur, walkPause);
			if (owner.getMoveController().isNextRouteStepChosen()) {
				RouteStep next = owner.getMoveController().getCurrentStep();
				long departDelay = walkPause;
				if (cur.getDepartureMotion() != 0 && walkPause >= DEPARTURE_MOTION_DELAY_MS
					&& (walkPause > DEPARTURE_MOTION_DELAY_MS || (cur.getArrivalMotion() == 0 && cur.getStayMotion() == 0)))
					departDelay = walkPause - DEPARTURE_MOTION_DELAY_MS;
				ThreadPoolManager.getInstance().schedule(() -> {
					if (npcAI.isInState(AIState.WALKING) && npcAI.getSubState() == AISubState.WALK_PATH
						&& !owner.getMoveController().isStarted() && owner.getMoveController().getCurrentStep() == next)
						departToStep(npcAI, cur, next);
				}, departDelay);
			}
		}
	}

	private static void sendArrivalPackets(Npc owner, RouteStep step, int restTime) {
		if (step.getArrivalMsg() != 0)
			PacketSendUtility.broadcastPacket(owner, new SM_SYSTEM_MESSAGE(ChatType.NPC, owner, step.getArrivalMsg()));
		if (step.getArrivalMotion() != 0)
			PacketSendUtility.broadcastPacket(owner, new SM_SHOW_NPC_MOTION(owner.getObjectId(), MotionType.WAYPOINT, step.getArrivalMotion()));
		if (restTime > 0 && step.getStayMotion() != 0) {
			owner.setWaypointMotion(0);
			owner.setWaypointRestMotion(true);
			PacketSendUtility.broadcastPacket(owner, new SM_SHOW_NPC_MOTION(owner.getObjectId(), MotionType.REST, step.getStayMotion(), restTime));
		}
	}

	private static void departToStep(NpcAI npcAI, RouteStep prev, RouteStep next) {
		Npc owner = npcAI.getOwner();
		if (prev.getDepartureMsg() != 0)
			PacketSendUtility.broadcastPacket(owner, new SM_SYSTEM_MESSAGE(ChatType.NPC, owner, prev.getDepartureMsg()));
		if (prev.getDepartureMotion() != 0)
			PacketSendUtility.broadcastPacket(owner, new SM_SHOW_NPC_MOTION(owner.getObjectId(), MotionType.WAYPOINT, prev.getDepartureMotion()));

		boolean moveChanged = next.getMoveMotion() != prev.getMoveMotion() || (next.getStepIndex() == 0 && next.getMoveMotion() != 0);
		boolean hasRest = owner.hasWaypointRestMotion();
		boolean sendMove = next.getMoveMotion() != 0 && (moveChanged || hasRest);

		// Differs from retail: retail sends WAYPOINT and MOVE back-to-back in the same tick, which lets the client overwrite the
		// one-shot index before the next render frame reads it. Delaying MOVE lets the departure animation start first.
		if (prev.getDepartureMotion() != 0 && sendMove) {
			ThreadPoolManager.getInstance().schedule(() -> {
				if (npcAI.isInState(AIState.WALKING) && owner.isSpawned()) {
					EmoteManager.applyWaypointMoveMotion(owner, next.getMoveMotion());
					owner.getMoveController().moveToNextPoint();
				}
			}, DEPARTURE_MOTION_DELAY_MS);
			return;
		}
		boolean clearOnDepart = hasRest || (moveChanged && next.getMoveMotion() == 0 && next.getArrivalMotion() == 0 && next.getStayMotion() == 0);
		if (sendMove)
			EmoteManager.applyWaypointMoveMotion(owner, next.getMoveMotion());
		else if (clearOnDepart) {
			EmoteManager.applyWaypointMoveMotion(owner, 0);
			if (next.getMoveMotion() == 0)
				applySpawnDefaultStance(owner);
		}
		owner.getMoveController().moveToNextPoint();
	}

	private static void applySpawnDefaultStance(Npc owner) {
		int spawnState = owner.getSpawn() != null ? owner.getSpawn().getState() : 0;
		if ((spawnState & CreatureState.WEAPON_EQUIPPED.getId()) != 0)
			EmoteManager.emoteStartRunning(owner, true);
		else if (spawnState == CreatureState.ACTIVE.getId())
			EmoteManager.emoteStartRunning(owner, false);
		else
			EmoteManager.emoteStartWalking(owner);
	}

	private static void chooseNextRandomPoint(NpcAI npcAI) {
		Npc owner = npcAI.getOwner();
		owner.getMoveController().abortMove();

		ThreadPoolManager.getInstance().schedule(new Runnable() {

			@Override
			public void run() {
				if (!npcAI.isInState(AIState.WALKING))
					return;
				int randomWalkRange = owner.getSpawn().getRandomWalkRange();
				int diameter = randomWalkRange * 2;
				float nextX = Rnd.nextFloat(diameter) - randomWalkRange + owner.getSpawn().getX();
				float nextY = Rnd.nextFloat(diameter) - randomWalkRange + owner.getSpawn().getY();
				if (GeoDataConfig.MODE == Mode.ON) {
					Vector3f loc = GeoService.getInstance().findMovementCollision(owner, nextX, nextY, RANDOM_WALK_GEO_FLAGS, IgnoreProperties.of(owner.getRace()));
					owner.getMoveController().moveToPoint(loc.x, loc.y, loc.z);
				} else {
					owner.getMoveController().moveToPoint(nextX, nextY, owner.getZ());
				}
			}
		}, Rnd.get(AIConfig.MINIMIMUM_DELAY, AIConfig.MAXIMUM_DELAY) * 1000);
	}

	public static void stopWalking(NpcAI npcAI) {
		npcAI.getOwner().getMoveController().abortMove();
		npcAI.setStateIfNot(AIState.IDLE);
		if (npcAI.getSubState() != AISubState.FREEZE)
			npcAI.setSubStateIfNot(AISubState.NONE);
		EmoteManager.emoteStopWalking(npcAI.getOwner());
	}

	public static boolean isArrivedAtPoint(NpcAI npcAI) {
		return npcAI.getOwner().getMoveController().isReachedPoint();
	}
}
