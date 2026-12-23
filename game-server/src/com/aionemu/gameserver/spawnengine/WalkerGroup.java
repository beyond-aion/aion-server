package com.aionemu.gameserver.spawnengine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.ai.AILogger;
import com.aionemu.gameserver.ai.AIState;
import com.aionemu.gameserver.ai.AISubState;
import com.aionemu.gameserver.ai.NpcAI;
import com.aionemu.gameserver.ai.manager.WalkManager;
import com.aionemu.gameserver.configs.main.GeoDataConfig;
import com.aionemu.gameserver.configs.main.GeoDataConfig.Mode;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.state.CreatureState;
import com.aionemu.gameserver.model.templates.spawns.SpawnTemplate;
import com.aionemu.gameserver.model.templates.stats.StatsTemplate;
import com.aionemu.gameserver.model.templates.walker.RouteStep;
import com.aionemu.gameserver.model.templates.zone.Point2D;
import com.aionemu.gameserver.utils.PositionUtil;
import com.aionemu.gameserver.world.geo.GeoService;

/**
 * @author vlog, Rolandas
 */
public class WalkerGroup {

	private static final Logger log = LoggerFactory.getLogger(WalkerGroup.class);
	/** Half height of the window in which the ground of a group member is searched, so a member cannot snap to a floor 3 m or more above or below. */
	private static final float GROUND_SEARCH_RANGE = 3;

	private final List<ClusteredNpc> members;
	private final WalkerGroupType type;
	private final float walkerXpos;
	private final float walkerYpos;
	private final float groupWalkSpeed;
	private final float groupRunSpeedFight;
	private final int[] memberSteps;
	private volatile int groupStep;
	private final String versionId;
	private boolean isSpawned;

	public WalkerGroup(List<ClusteredNpc> members) {
		this.members = members.stream().sorted(Comparator.comparing(ClusteredNpc::getWalkerIndex, Comparator.nullsLast(Comparator.naturalOrder())).reversed())
			.collect(Collectors.toList());
		memberSteps = new int[members.size()];
		walkerXpos = members.getFirst().getX();
		walkerYpos = members.getFirst().getY();
		type = members.getFirst().getWalkTemplate().getType();
		versionId = members.getFirst().getWalkTemplate().getVersionId();
		float maxWalk = 0;
		float maxRunFight = 0;
		for (ClusteredNpc snpc : this.members) {
			StatsTemplate stats = snpc.getNpc().getObjectTemplate().getStatsTemplate();
			maxWalk = Math.max(maxWalk, stats.getGroupWalkSpeed());
			maxRunFight = Math.max(maxRunFight, stats.getGroupRunSpeedFight());
		}
		groupWalkSpeed = maxWalk;
		groupRunSpeedFight = maxRunFight;
	}

	public void form() {
		if (getWalkType() == WalkerGroupType.SQUARE) {
			int[] rows = members.getFirst().getWalkTemplate().getRows();
			if (IntStream.of(rows).sum() != members.size()) {
				log.warn("Invalid row sizes for walk cluster {}", members.getFirst().getWalkTemplate().getRouteId());
			}
			if (rows.length == 1) {
				// Line formation: distance 2 meters from each other (divide by 2 and multiple by 2)
				// negative at left hand and positive at the right hand
				float bounds = (float) members.stream().mapToDouble(cNpc -> cNpc.getNpc().getObjectTemplate().getBoundRadius().getSide()).sum();
				float distance = (1 - members.size()) / 2f * (WalkerGroupShift.DISTANCE + bounds);
				Point2D origin = new Point2D(walkerXpos, walkerYpos);
				Point2D destination = new Point2D(members.getFirst().getWalkTemplate().getRouteStep(1).getX(),
					members.getFirst().getWalkTemplate().getRouteStep(1).getY());
				for (int i = 0; i < members.size(); i++, distance += WalkerGroupShift.DISTANCE) {
					WalkerGroupShift shift = new WalkerGroupShift(distance, 0);
					Point2D loc = getLinePoint(origin, destination, shift);
					ClusteredNpc clusteredNpc = members.get(i);
					clusteredNpc.set(shift);
					clusteredNpc.setX(loc.getX());
					clusteredNpc.setY(loc.getY());
					Npc member = clusteredNpc.getNpc();
					member.setWalkerGroup(this);
					// distance += npc.getObjectTemplate().getBoundRadius().getSide();
				}
			} else if (rows.length != 0) {
				float[] rowDistances = new float[rows.length - 1];
				float coronalDist = 0;
				for (int i = 0; i < rows.length - 1; i++) {
					if (rows[i] % 2 != rows[i + 1] % 2)
						rowDistances[i] = 0.86602540378443864676372317075294f * WalkerGroupShift.DISTANCE;
					else
						rowDistances[i] = WalkerGroupShift.DISTANCE;
					coronalDist -= rowDistances[i];
				}
				Point2D origin = new Point2D(walkerXpos, walkerYpos);
				Point2D destination = new Point2D(members.getFirst().getWalkTemplate().getRouteStep(1).getX(),
					members.getFirst().getWalkTemplate().getRouteStep(1).getY());
				int index = 0;
				for (int i = 0; i < rows.length; i++) {
					float sagittalDist = (1 - rows[i]) / 2f * WalkerGroupShift.DISTANCE;
					for (int j = 0; j < rows[i]; j++, sagittalDist += WalkerGroupShift.DISTANCE) {
						if (index > members.size() - 1)
							break;
						WalkerGroupShift shift = new WalkerGroupShift(sagittalDist, coronalDist);
						Point2D loc = getLinePoint(origin, destination, shift);
						ClusteredNpc cnpc = members.get(index++);
						cnpc.set(shift);
						cnpc.setX(loc.getX());
						cnpc.setY(loc.getY());
						cnpc.getNpc().setWalkerGroup(this);
					}
					if (i < rows.length - 1)
						coronalDist += rowDistances[i];
				}
			}
		} else if (getWalkType() == WalkerGroupType.POINT) {
			log.warn("No formation specified for walk cluster {}", members.getFirst().getWalkTemplate().getRouteId());
		}
	}

	/**
	 * Returns coordinates of NPC in 2D from the initial spawn location
	 * 
	 * @param origin
	 *          - initial spawn location
	 * @param destination
	 *          - point of next move
	 * @param shift
	 *          - distance from origin located in lines perpendicular to destination; for SagittalShift if negative then located to the left from
	 *          origin, otherwise, to the right for CoronalShift if negative then located to back, otherwise to the front
	 */
	public static Point2D getLinePoint(Point2D origin, Point2D destination, WalkerGroupShift shift) {
		// TODO: implement angle shift
		WalkerGroupShift dir = getShiftSigns(origin, destination);
		Point2D result;
		if (origin.getY() - destination.getY() == 0) {
			return new Point2D(origin.getX() + dir.getCoronalShift() * shift.getCoronalShift(),
				origin.getY() - dir.getSagittalShift() * shift.getSagittalShift());
		} else if (origin.getX() - destination.getX() == 0) {
			return new Point2D(origin.getX() + dir.getCoronalShift() * shift.getSagittalShift(),
				origin.getY() + dir.getCoronalShift() * shift.getCoronalShift());
		} else {
			double slope = (origin.getX() - destination.getX()) / (origin.getY() - destination.getY());
			double dx = Math.abs(shift.getSagittalShift()) / Math.sqrt(1 + slope * slope);
			if (shift.getSagittalShift() * dir.getCoronalShift() < 0)
				result = new Point2D((float) (origin.getX() - dx), (float) (origin.getY() + dx * slope));
			else
				result = new Point2D((float) (origin.getX() + dx), (float) (origin.getY() - dx * slope));
		}
		if (shift.getCoronalShift() != 0) {
			Point2D rotatedShift;
			if (shift.getSagittalShift() != 0) {
				rotatedShift = getLinePoint(origin, destination,
					new WalkerGroupShift(Math.signum(shift.getSagittalShift()) * Math.abs(shift.getCoronalShift()), 0));
			} else {
				rotatedShift = getLinePoint(origin, destination, new WalkerGroupShift(Math.abs(shift.getCoronalShift()), 0));
			}

			// since it's rotated, and perpendicular, dx and dy are reciprocal when not rotated
			float dx = Math.abs(origin.getX() - rotatedShift.getX());
			float dy = Math.abs(origin.getY() - rotatedShift.getY());
			if (shift.getCoronalShift() < 0) {
				if (dir.getSagittalShift() < 0 && dir.getCoronalShift() < 0) {
					result = new Point2D(result.getX() + dy, result.getY() + dx);
				} else if (dir.getSagittalShift() > 0 && dir.getCoronalShift() > 0) {
					result = new Point2D(result.getX() - dy, result.getY() - dx);
				} else if (dir.getSagittalShift() < 0 && dir.getCoronalShift() > 0) {
					result = new Point2D(result.getX() + dy, result.getY() - dx);
				} else if (dir.getSagittalShift() > 0 && dir.getCoronalShift() < 0) {
					result = new Point2D(result.getX() - dy, result.getY() + dx);
				}
			} else {
				if (dir.getSagittalShift() < 0 && dir.getCoronalShift() < 0) {
					result = new Point2D(result.getX() - dy, result.getY() - dx);
				} else if (dir.getSagittalShift() > 0 && dir.getCoronalShift() > 0) {
					result = new Point2D(result.getX() + dy, result.getY() + dx);
				} else if (dir.getSagittalShift() < 0 && dir.getCoronalShift() > 0) {
					result = new Point2D(result.getX() - dy, result.getY() + dx);
				} else if (dir.getSagittalShift() > 0 && dir.getCoronalShift() < 0) {
					result = new Point2D(result.getX() + dy, result.getY() - dx);
				}
			}
		}
		return result;
	}

	/*
	 * Return a normalized direction vector
	 */
	private static WalkerGroupShift getShiftSigns(Point2D origin, Point2D destination) {
		float dx = Math.signum(destination.getX() - origin.getX());
		float dy = Math.signum(destination.getY() - origin.getY());
		return new WalkerGroupShift(dx, dy);
	}

	/**
	 * Records the route step of a member. Members call it from their own work queues, so it takes the group lock like {@link #targetReached}.
	 */
	public void setStep(Npc member, int step) {
		synchronized (members) {
			int currentStep = 0;
			for (int i = 0; i < members.size(); i++) {
				if (memberSteps[i] > currentStep)
					currentStep = memberSteps[i];
				if (members.get(i).getNpc().equals(member)) {
					AILogger.info(members.get(i).getNpc().getAi(), "Setting step to " + step);
					memberSteps[i] = step;
				}
			}
			if (step > currentStep || step == 0)
				groupStep = step;
		}
	}

	/**
	 * Called in the work queue of a member that arrived at its route point. Under the group lock it decides which waiting members keep waiting and which walk
	 * on. Each member then gets its order in its own work queue (the arrived member at once, the others queued if busy), where the member checks that it still
	 * waits for the group. No member's movement is changed from the work queue of another member.
	 */
	public void targetReached(NpcAI npcAI) {
		List<Npc> keepWaiting = new ArrayList<>();
		List<Npc> walkOn = new ArrayList<>();
		synchronized (members) {
			npcAI.setSubStateIfNot(AISubState.WALK_WAIT_GROUP);
			boolean canProceed = true;
			for (int i = 0; i < members.size(); i++) {
				Npc npc = members.get(i).getNpc();
				if (npc.isDead() || npc.getAi().getSubState() == AISubState.WALK_WAIT_GROUP)
					continue;
				if (npc.getAi().getState() != AIState.WALKING || memberSteps[i] != groupStep) {
					canProceed = false;
					break;
				}
				float speed = npc.getGameStats().getMovementSpeedFloat();
				double dist = PositionUtil.getDistance(npc, npc.getMoveController().getTargetX2(), npc.getMoveController().getTargetY2(),
					npc.getMoveController().getTargetZ2());
				if (speed <= 0 || dist / speed >= 1.0) {
					canProceed = false;
					break;
				}
			}

			for (int i = 0; i < members.size(); i++) {
				ClusteredNpc snpc = members.get(i);
				if (!snpc.getNpc().isDead() && snpc.getNpc().getAi().getSubState() == AISubState.WALK_WAIT_GROUP) {
					if (memberSteps[i] == groupStep && !canProceed)
						keepWaiting.add(snpc.getNpc());
					else
						walkOn.add(snpc.getNpc());
				}
			}
		}
		for (Npc npc : keepWaiting)
			npc.getWorkQueue().run(() -> {
				if (isWaitingForGroup(npc))
					npc.getMoveController().abortMove();
			});
		for (Npc npc : walkOn)
			npc.getWorkQueue().run(() -> {
				if (isWaitingForGroup(npc))
					WalkManager.targetReached((NpcAI) npc.getAi());
			});
	}

	private static boolean isWaitingForGroup(Npc npc) {
		return !npc.isDead() && npc.getAi().getSubState() == AISubState.WALK_WAIT_GROUP;
	}

	public float getGroupSpeed(boolean isCombatRun) {
		return isCombatRun ? groupRunSpeedFight : groupWalkSpeed;
	}

	public boolean isSpawned() {
		return isSpawned;
	}

	public void spawn() {
		for (ClusteredNpc snpc : members) {
			float height = getHeight(snpc);
			snpc.spawn(height);
		}
		isSpawned = true;
	}

	public void respawn(Npc npc) {
		for (int index = 0; index < members.size(); index++) {
			ClusteredNpc snpc = members.get(index);
			if (snpc.getNpc().getNpcId() == npc.getNpcId() && (npc.getSpawn().getWalkerIndex() == null && snpc.getNpc().isDead()
				|| npc.getSpawn().getWalkerIndex() != null && npc.getSpawn().getWalkerIndex().equals(snpc.getWalkerIndex()))) {
				RouteStep step;
				int stepIndex;
				synchronized (members) {
					memberSteps[index] = Math.max(0, groupStep - 1);
					stepIndex = memberSteps[index];
					step = snpc.getWalkTemplate().getRouteStep(stepIndex);
					snpc.setNpc(npc, step);
				}
				float z = getGroundZ(npc, npc.getSpawn().getWorldId(), snpc.getInstance(), snpc.getX(), snpc.getY(), step.getZ());
				npc.getMoveController().setWalkerTemplate(snpc.getWalkTemplate(), stepIndex);
				snpc.spawn(z);
				break;
			}
		}
	}

	public void despawn() {
		for (ClusteredNpc snpc : members) {
			snpc.despawn();
			// reset positions
			form();
			Arrays.fill(memberSteps, 0);
			groupStep = 0;
		}
		isSpawned = false;
	}

	public ClusteredNpc getClusterData(Npc npc) {
		for (ClusteredNpc snpc : members) {
			if (snpc.getNpc().equals(npc))
				return snpc;
		}
		return null;
	}

	private static float getHeight(ClusteredNpc snpc) {
		SpawnTemplate template = snpc.getNpc().getSpawn();
		return getGroundZ(snpc.getNpc(), template.getWorldId(), snpc.getInstance(), snpc.getX(), snpc.getY(), template.getZ());
	}

	/**
	 * Height of a group member at its own x/y. Searches the ground within {@link #GROUND_SEARCH_RANGE} around z, so the member follows slopes instead of
	 * keeping the height of the route centre line. Returns z when geo data is not used, when the npc flies or will fly once spawned, or when no ground is found.
	 */
	public static float getGroundZ(Npc npc, int worldId, int instanceId, float x, float y, float z) {
		if (GeoDataConfig.MODE != Mode.ON || spawnsFlying(npc))
			return z;
		float groundZ = GeoService.getInstance().getZ(worldId, x, y, z + GROUND_SEARCH_RANGE, z - GROUND_SEARCH_RANGE, instanceId);
		return Float.isNaN(groundZ) ? z : groundZ;
	}

	/**
	 * Whether the NPC flies once spawned: the state it gets on spawn, chosen like in NpcController#onBeforeSpawn.
	 */
	private static boolean spawnsFlying(Npc npc) {
		if (npc.isInFlyingState())
			return true;
		SpawnTemplate spawn = npc.getSpawn();
		int state = spawn.getState() > 0 ? spawn.getState() : npc.getObjectTemplate().getState();
		if (state <= 0)
			return spawn.isAerialSpawn();
		return (state & CreatureState.FLYING.getId()) != 0 && (state & CreatureState.RESTING.getId()) == 0;
	}

	public int getPool() {
		return members.size();
	}

	public WalkerGroupType getWalkType() {
		return type;
	}

	public int getGroupStep() {
		return groupStep;
	}

	public String getVersionId() {
		return versionId;
	}

}
