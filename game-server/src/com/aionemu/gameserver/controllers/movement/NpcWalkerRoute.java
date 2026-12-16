package com.aionemu.gameserver.controllers.movement;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.manager.WalkManager;
import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.geoEngine.navigation.model.Graph;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.templates.spawns.SpawnTemplate;
import com.aionemu.gameserver.model.templates.walker.RouteStep;
import com.aionemu.gameserver.model.templates.walker.WalkerTemplate;
import com.aionemu.gameserver.model.templates.walker.WalkerTemplate.LoopType;
import com.aionemu.gameserver.model.templates.zone.Point2D;
import com.aionemu.gameserver.spawnengine.WalkerFormator;
import com.aionemu.gameserver.spawnengine.WalkerGroup;
import com.aionemu.gameserver.world.geo.GeoService;

final class NpcWalkerRoute {

	private static final Logger log = LoggerFactory.getLogger(NpcWalkerRoute.class);
	/**
	 * Metres above the spawn point at which the ground query for the way home starts, see {@link #homeZ}.
	 */
	private static final float HOME_GROUND_LIFT = 2f;
	private static final float HOME_GROUND_SEARCH_DISTANCE = 100f;

	private final Npc owner;
	private final NpcMoveGoal goal;

	private WalkerTemplate walkerTemplate;
	private RouteStep currentStep;
	private boolean isStop;
	/**
	 * A walker walks back to its route point instead of the spawn point; set by {@link NpcMoveController#returnToRouteStep}.
	 */
	private boolean returningToRoute;

	NpcWalkerRoute(Npc owner, NpcMoveGoal goal) {
		this.owner = owner;
		this.goal = goal;
	}

	WalkerTemplate getWalkerTemplate() {
		return walkerTemplate;
	}

	void setWalkerTemplate(WalkerTemplate walkerTemplate, int stepIndex) {
		this.walkerTemplate = walkerTemplate;
		this.currentStep = walkerTemplate.getRouteStep(stepIndex);
	}

	void setRouteStep(RouteStep step) {
		Point2D dest = null;
		if (owner.getWalkerGroup() != null) {
			dest = WalkerGroup.getLinePoint(new Point2D(currentStep.getX(), currentStep.getY()), new Point2D(step.getX(), step.getY()),
					owner.getWalkerGroup().getClusterData(owner));
			goal.setPointZ(WalkerGroup.getGroundZ(owner, owner.getWorldId(), owner.getInstanceId(), dest.getX(), dest.getY(), step.getZ()));
			owner.getWalkerGroup().setStep(owner, step.getStepIndex());
		} else {
			goal.setPointZ(step.getZ());
			this.isStop = walkerTemplate.getLoopType() == LoopType.NONE && step.isLastStep();
		}
		this.currentStep = step;
		goal.setPointXY(dest == null ? step.getX() : dest.getX(), dest == null ? step.getY() : dest.getY());
		goal.setDestination(Destination.POINT);
	}

	RouteStep getCurrentStep() {
		return currentStep;
	}

	boolean isNextRouteStepChosen() {
		if (isStop) {
			if (owner.getAi() instanceof NpcAI npcAI)
				WalkManager.stopWalking(npcAI);
			return false;
		}
		if (walkerTemplate == null) {
			if (owner.getAi() instanceof NpcAI npcAI)
				WalkManager.stopWalking(npcAI);
			if (WalkerFormator.processClusteredNpc(owner, owner.getWorldId(), owner.getInstanceId())) {
				return false;
			}

			WalkerTemplate template = DataManager.WALKER_DATA.getWalkerTemplate(owner.getSpawn().getWalkerId());
			if (template == null) {
				log.warn("Bad walker id {} of {}", owner.getSpawn().getWalkerId(), owner);
				return false;
			}
			setWalkerTemplate(template, 0);
		}
		List<RouteStep> routeSteps = walkerTemplate.getRouteSteps();
		RouteStep nextStep = currentStep.isLastStep() ? routeSteps.get(0) : routeSteps.get(currentStep.getStepIndex() + 1);
		setRouteStep(nextStep);
		return true;
	}

	boolean isChangingDirection() {
		return currentStep.getStepIndex() == 0;
	}

	boolean isStop() {
		return isStop;
	}

	boolean isReturningToRoute() {
		return returningToRoute;
	}

	void setReturningToRoute(boolean returningToRoute) {
		this.returningToRoute = returningToRoute;
	}

	/**
	 * Whether a returning NPC stands at its goal: the route point of a walker, otherwise its spawn point.
	 */
	boolean isAtReturnGoal() {
		return returningToRoute ? goal.isReachedPoint() : owner.isAtSpawnLocation();
	}

	/** The goal of a return: the route point when the NPC walks back to its route (a given route step starts that), else its spawn point. */
	ReturnGoal prepareReturnGoal(RouteStep routeStep) {
		if (!returningToRoute && routeStep != null) {
			setRouteStep(routeStep);
			returningToRoute = true;
		}
		if (returningToRoute)
			return new ReturnGoal(goal.pointX(), goal.pointY(), goal.pointZ(), owner.getHeading(), true);
		SpawnTemplate spawn = owner.getSpawn();
		return new ReturnGoal(spawn.getX(), spawn.getY(), spawn.getZ(), spawn.getHeading(), false);
	}

	/** Restores the route goal which resetMoveState clears before teleport notification. */
	void restoreReturnGoal(ReturnGoal returnGoal) {
		if (!returnGoal.routeGoal())
			return;
		goal.setPoint(returnGoal.x(), returnGoal.y(), returnGoal.z());
		goal.setDestination(Destination.POINT);
	}

	/**
	 * The height of the point a returning NPC walks to: the spawn height, or the ground height at the spawn point when the spawn point has
	 * no navigation node but the ground there has one (a spawn point slightly above or below the walkable ground). Without this the search
	 * to such a spawn point always fails.
	 */
	float homeZ(SpawnTemplate spawn, Graph graph) {
		if (graph.nodeAt(new float[]{spawn.getX(), spawn.getY(), spawn.getZ()}) >= 0) {
			return spawn.getZ();
		}
		float groundZ = GeoService.getInstance().getBestGroundZ(owner.getWorldId(), spawn.getX(), spawn.getY(), spawn.getZ() + HOME_GROUND_LIFT,
				HOME_GROUND_SEARCH_DISTANCE, owner.getInstanceId());
		if (!Float.isNaN(groundZ) && graph.nodeAt(new float[]{spawn.getX(), spawn.getY(), groundZ}) >= 0) {
			return groundZ;
		}
		return spawn.getZ();
	}
}
