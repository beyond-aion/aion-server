package com.aionemu.gameserver.ai.manager;

import java.util.List;

import com.aionemu.commons.utils.Rnd;
import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.AISubState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.NpcReturnTrip;
import com.aionemu.gameserver.ai.NpcTimer;
import com.aionemu.gameserver.configs.main.AIConfig;
import com.aionemu.gameserver.configs.main.GeoDataConfig;
import com.aionemu.gameserver.configs.main.GeoDataConfig.Mode;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.geoEngine.collision.CollisionIntention;
import com.aionemu.gameserver.geoEngine.collision.IgnoreProperties;
import com.aionemu.gameserver.geoEngine.math.Vector3f;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.templates.walker.RouteStep;
import com.aionemu.gameserver.model.templates.walker.WalkerTemplate;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * @author ATracer
 */
public class WalkManager {

	public static byte RANDOM_WALK_GEO_FLAGS = (byte) (CollisionIntention.CANT_SEE_COLLISIONS.getId() | CollisionIntention.WALK.getId() | CollisionIntention.PHYSICAL_SEE_THROUGH.getId());
	/**
	 * Points tried for a random walk goal on the navigation graph before the geo path is used (5 attempts).
	 */
	private static final int NAVIGATION_GOAL_ATTEMPTS = 5;
	/**
	 * Starts the random or route walk of the NPC in its work queue: at once when the calling thread owns it or it is free, otherwise queued.
	 */
	public static void startWalking(NpcAI npcAI) {
		npcAI.getWorkQueue().run(() -> startWalkingInWorkQueue(npcAI));
	}

	/**
	 * @return True, if the npc started walking. False if walking is disabled, not supported, or the npc is already walking.
	 */
	private static boolean startWalkingInWorkQueue(NpcAI npcAI) {
		if (!AIConfig.ACTIVE_NPC_MOVEMENT || !npcAI.getOwner().isSpawned() || npcAI.isReturningHome())
			return false; // a NPC on its way home walks home first, the walk starts at its route point
		return startRandomWalking(npcAI) || startRouteWalking(npcAI);
	}

	/**
	 * @return the route point a path walker walks to on its way home, null if it has no active route (then it walks to its spawn point)
	 */
	public static RouteStep findReturnRouteStep(Npc owner) {
		if (!AIConfig.ACTIVE_NPC_MOVEMENT || !owner.isSpawned() || !owner.isPathWalker())
			return null;
		if (owner.getMoveController().getWalkerTemplate() == null) {
			WalkerTemplate template = DataManager.WALKER_DATA.getWalkerTemplate(owner.getSpawn().getWalkerId());
			if (template == null)
				return null;
			owner.getMoveController().setWalkerTemplate(template, 0);
		}
		return findNextRoutStep(owner);
	}

	/**
	 * A walker that reached its route point on the way home continues as walking: the walk mode and the walk state start here.
	 *
	 * @return true if the walk continued, false if the NPC was not walking home to a route point
	 */
	public static boolean resumeRouteAfterReturn(NpcAI npcAI, NpcReturnTrip trip) {
		if (!npcAI.getOwner().getMoveController().isReturningToRoute())
			return false;
		Npc owner = npcAI.getOwner();
		if (!owner.isPathWalker())
			return false;
		RouteStep nextStep = findNextRoutStep(owner);
		if (nextStep == null)
			return false;
		if (!npcAI.claimReturnTripRouteCompletion(trip))
			return true; // this arrival is stale or already consumed; do not fall through into spawn-home handling
		owner.getMoveController().clearReturningToRoute();
		if (!owner.isSpawned() || owner.isDead() || !npcAI.isInState(AIState.WALKING) || !npcAI.isInSubState(AISubState.WALK_PATH))
			return true;
		owner.getMoveController().setRouteStep(nextStep);
		EmoteManager.emoteStartWalking(owner);
		startRouteStepNow(npcAI, nextStep);
		return true;
	}

	private static boolean startRandomWalking(NpcAI npcAI) {
		if (!npcAI.getOwner().isRandomWalker())
			return false;
		if (!npcAI.setStateIfNot(AIState.WALKING))
			return false;
		npcAI.getWorkQueue().cancelActionTimers();
		if (!npcAI.setSubStateIfNot(AISubState.WALK_RANDOM))
			return false;
		EmoteManager.emoteStartWalking(npcAI.getOwner());
		chooseNextRandomPoint(npcAI);
		return true;
	}

	private static boolean startRouteWalking(NpcAI npcAI) {
		Npc owner = npcAI.getOwner();
		if (!owner.isPathWalker())
			return false;
		if (owner.getMoveController().getWalkerTemplate() == null) {
			WalkerTemplate template = DataManager.WALKER_DATA.getWalkerTemplate(owner.getSpawn().getWalkerId());
			if (template == null)
				return false;
			owner.getMoveController().setWalkerTemplate(template, 0);
		}
		if (!npcAI.setStateIfNot(AIState.WALKING))
			return false;
		npcAI.getWorkQueue().cancelActionTimers();
		if (!npcAI.setSubStateIfNot(AISubState.WALK_PATH))
			return false;
		RouteStep nextStep = findNextRoutStep(owner);
		owner.getMoveController().setRouteStep(nextStep);
		EmoteManager.emoteStartWalking(npcAI.getOwner());
		startRouteStepNow(npcAI, nextStep);
		return true;
	}

	/**
	 * @param npcAI
	 * @param x
	 * @param y
	 * @param z
	 */
	public static void startForcedWalking(NpcAI npcAI, float x, float y, float z) {
		npcAI.getWorkQueue().run(() -> startForcedWalkingInWorkQueue(npcAI, x, y, z));
	}

	private static void startForcedWalkingInWorkQueue(NpcAI npcAI, float x, float y, float z) {
		npcAI.setStateIfNot(AIState.FORCED_WALKING);
		npcAI.setSubStateIfNot(AISubState.NONE);
		npcAI.getWorkQueue().cancelActionTimers();
		EmoteManager.emoteStartWalking(npcAI.getOwner());
		Npc owner = npcAI.getOwner();
		if (owner.isSpawned() && !owner.isDead() && npcAI.isInState(AIState.FORCED_WALKING))
			owner.getMoveController().forcedMoveToPoint(x, y, z);
	}

	/**
	 * @param owner
	 * @return
	 */
	protected static RouteStep findNextRoutStep(Npc owner) {
		RouteStep currentStep = owner.getMoveController().getCurrentStep();
		RouteStep nextStep = null;
		if (currentStep.getStepIndex() != 0) {
			nextStep = findNextRouteStepAfterPause(owner, currentStep);
		} else {
			nextStep = findClosestRouteStep(owner);
		}
		return nextStep;
	}

	/**
	 * @param owner
	 * @return
	 */
	protected static RouteStep findClosestRouteStep(Npc owner) {
		List<RouteStep> route = owner.getMoveController().getWalkerTemplate().getRouteSteps();
		RouteStep nextStep = null;
		if (owner.getWalkerGroup() != null) {
			nextStep = route.get(owner.getWalkerGroup().getGroupStep());
		} else {
			double closestDist = 0;
			float x = owner.getX();
			float y = owner.getY();
			float z = owner.getZ();
			for (RouteStep step : route) {
				double stepDist = PositionUtil.getDistance(x, y, z, step.getX(), step.getY(), step.getZ());
				if (closestDist == 0 || stepDist < closestDist) {
					closestDist = stepDist;
					nextStep = step;
				}
			}
		}
		return nextStep;
	}

	/**
	 * @param owner
	 * @param route
	 * @param currentStep
	 * @return
	 */
	protected static RouteStep findNextRouteStepAfterPause(Npc owner, RouteStep currentStep) {
		if (PositionUtil.isInRange(owner, currentStep.getX(), currentStep.getY(), currentStep.getZ(), 1)) {
			List<RouteStep> route = owner.getMoveController().getWalkerTemplate().getRouteSteps();
			if (currentStep.isLastStep())
				return route.get(0);
			else
				return route.get(currentStep.getStepIndex() + 1);
		}
		return currentStep;
	}

	/**
	 * @param npcAI
	 */
	public static void targetReached(final NpcAI npcAI) {
		if (npcAI.isInState(AIState.WALKING)) {
			npcAI.setReturningHome(false); // safety reset: a return flag must not outlive the walk state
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
				case TALK:
					npcAI.setStateIfNot(AIState.IDLE);
					npcAI.getOwner().getMoveController().abortMove();
					break;
			}
		} else if (npcAI.isInState(AIState.FORCED_WALKING)) {
			npcAI.getOwner().getMoveController().abortMove();
			npcAI.setStateIfNot(AIState.IDLE);
			npcAI.think();
		}
	}

	/**
	 * @param npcAI
	 */
	protected static void chooseNextRouteStep(NpcAI npcAI) {
		int walkPause = npcAI.getOwner().getMoveController().getCurrentStep().getRestTime();
		if (walkPause == 0) {
			npcAI.getOwner().getMoveController().resetMove();
			if (npcAI.getOwner().getMoveController().isNextRouteStepChosen()) {
				RouteStep expectedStep = npcAI.getOwner().getMoveController().getCurrentStep();
				startRouteStepNow(npcAI, expectedStep);
			}
		} else {
			npcAI.getOwner().getMoveController().abortMove();
			if (npcAI.getOwner().getMoveController().isNextRouteStepChosen()) {
				RouteStep expectedStep = npcAI.getOwner().getMoveController().getCurrentStep();
				// a new movement intent cancels this timer (see NpcMoveController), so it never starts a route step over another walk
				npcAI.getWorkQueue().schedule(NpcTimer.MOVE_ACTION, System.currentTimeMillis() + walkPause, () -> startRouteStepNow(npcAI, expectedStep));
			}
		}
	}

	private static void startRouteStepNow(NpcAI npcAI, RouteStep expectedStep) {
		Npc owner = npcAI.getOwner();
		if (owner.isSpawned() && !owner.isDead() && npcAI.isInState(AIState.WALKING)
			&& npcAI.isInSubState(AISubState.WALK_PATH) && owner.getMoveController().getCurrentStep() == expectedStep)
			owner.getMoveController().moveToNextPoint();
	}

	/**
	 * @param npcAI
	 */
	private static void chooseNextRandomPoint(NpcAI npcAI) {
		Npc owner = npcAI.getOwner();
		owner.getMoveController().abortMove();

		long delayMs = Rnd.get(AIConfig.MINIMIMUM_DELAY, AIConfig.MAXIMUM_DELAY) * 1000L;
		npcAI.getWorkQueue().schedule(NpcTimer.MOVE_ACTION, System.currentTimeMillis() + delayMs, () -> {
			if (!owner.isSpawned() || owner.isDead() || !npcAI.isInState(AIState.WALKING) || !npcAI.isInSubState(AISubState.WALK_RANDOM))
				return;
			moveToRandomGoal(npcAI);
		});
	}

	/**
	 * Chooses the random goal (up to 5 attempts). With navigation, a point around the spawn gets its height from the
	 * ground query at the NPC's z, as the ring search does, and must be a node of the navigation graph. If no attempt gives such a goal, or
	 * navigation does not apply, the goal takes the geo path with the last point drawn.
	 */
	private static void moveToRandomGoal(NpcAI npcAI) {
		Npc owner = npcAI.getOwner();
		float[] point = null;
		// a flier keeps the straight geo path of its random walk, so it draws no navigation goal attempts
		if (owner.getMoveController().navigationApplies() && !owner.isFlying()) {
			for (int attempt = 1; attempt <= NAVIGATION_GOAL_ATTEMPTS; attempt++) {
				point = randomPointAroundSpawn(owner);
				float[] goal = owner.getMoveController().navigationGoalOrNull(point[0], point[1]);
				if (npcAI.isLogging()) {
					AILogger.moveinfo(owner, "random goal: attempt=" + attempt + " xy=" + point[0] + "," + point[1] + " result=" + (goal == null ? "rejected" : "ok"));
				}
				if (goal != null) {
					owner.getMoveController().moveToPoint(goal[0], goal[1], goal[2]);
					return;
				}
			}
			if (npcAI.isLogging()) {
				AILogger.moveinfo(owner, "random goal: no navigation goal in " + NAVIGATION_GOAL_ATTEMPTS + " attempts, geo path used");
			}
		}
		if (point == null) {
			point = randomPointAroundSpawn(owner);
		}
		moveToGeoRandomPoint(owner, point[0], point[1]);
	}

	/**
	 * A random point around the spawn, inside the random walk range of the spawn.
	 *
	 * @return {x, y}
	 */
	private static float[] randomPointAroundSpawn(Npc owner) {
		int randomWalkRange = owner.getSpawn().getRandomWalkRange();
		int diameter = randomWalkRange * 2;
		float nextX = Rnd.nextFloat(diameter) - randomWalkRange + owner.getSpawn().getX();
		float nextY = Rnd.nextFloat(diameter) - randomWalkRange + owner.getSpawn().getY();
		return new float[]{nextX, nextY};
	}

	/**
	 * The geo based goal: the height comes from the closest collision of the geo data, as before the navigation goal existed.
	 */
	private static void moveToGeoRandomPoint(Npc owner, float nextX, float nextY) {
		if (GeoDataConfig.MODE == Mode.ON && GeoDataConfig.GEO_NPC_MOVE) {
			Vector3f loc = GeoService.getInstance().getClosestCollision(owner, nextX, nextY, owner.getZ(), true, RANDOM_WALK_GEO_FLAGS, IgnoreProperties.of(owner.getRace()));
			owner.getMoveController().moveToPoint(loc.x, loc.y, loc.z);
		} else {
			owner.getMoveController().moveToPoint(nextX, nextY, owner.getZ());
		}
	}

	/**
	 * @param npcAI
	 */
	public static void stopWalking(NpcAI npcAI) {
		npcAI.getWorkQueue().run(() -> stopWalkingInWorkQueue(npcAI));
	}

	private static void stopWalkingInWorkQueue(NpcAI npcAI) {
		npcAI.getWorkQueue().cancelActionTimers();
		npcAI.getOwner().getMoveController().abortMove();
		npcAI.setStateIfNot(AIState.IDLE);
		if (npcAI.getSubState() != AISubState.FREEZE)
			npcAI.setSubStateIfNot(AISubState.NONE);
		EmoteManager.emoteStopWalking(npcAI.getOwner());
	}

	/**
	 * @param npcAI
	 * @return
	 */
	public static boolean isArrivedAtPoint(NpcAI npcAI) {
		return npcAI.getOwner().getMoveController().isReachedPoint();
	}
}
