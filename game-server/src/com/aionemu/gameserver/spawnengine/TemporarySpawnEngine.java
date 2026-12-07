package com.aionemu.gameserver.spawnengine;

import java.util.*;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.templates.event.EventTemplate;
import com.aionemu.gameserver.model.templates.spawns.SpawnGroup;
import com.aionemu.gameserver.model.templates.spawns.SpawnTemplate;
import com.aionemu.gameserver.world.WorldMapInstance;

/**
 * @author xTz, Neon
 */
public class TemporarySpawnEngine {

	private static final Map<SpawnGroup, Set<Integer>> spawnGroups = new HashMap<>();
	private static final Set<VisibleObject> spawnedObjects = new HashSet<>();
	private static final Object LOCK = new Object();
	private static final Logger log = LoggerFactory.getLogger(TemporarySpawnEngine.class);

	public static void onHourChange() {
		List<VisibleObject> expiredObjects;
		synchronized (LOCK) {
			expiredObjects = removeExpiredFromRegistry();
		}
		// deleted outside the lock, so no thread waits for an NPC while it holds the engine lock; still before spawn() runs, as before
		for (VisibleObject object : expiredObjects) {
			try {
				object.getController().deleteIfAliveOrCancelRespawn();
			} catch (Exception e) {
				log.error("Could not despawn expired temporary spawn {}", object, e);
			}
		}
		synchronized (LOCK) {
			spawn();
		}
	}

	/**
	 * Removes the objects that can despawn from the registry. Runs under the engine lock.
	 *
	 * @return the removed objects, to be deleted by the caller
	 */
	private static List<VisibleObject> removeExpiredFromRegistry() {
		List<VisibleObject> expiredObjects = new ArrayList<>();
		List<VisibleObject> remainingObjects = new ArrayList<>(spawnedObjects.size());
		spawnedObjects.forEach(object -> {
			if (object.getSpawn().getTemporarySpawn().canDespawn()) {
				expiredObjects.add(object);
			} else {
				remainingObjects.add(object);
			}
		});
		spawnedObjects.retainAll(remainingObjects);
		return expiredObjects;
	}

	private static void spawn() {
		Map<SpawnGroup, List<VisibleObject>> spawnedBySpawnGroup = spawnedObjects.stream().collect(Collectors.groupingBy(o -> o.getSpawn().getGroup()));
		spawnGroups.forEach((spawn, instanceIds) -> {
			if (instanceIds.isEmpty())
				return;
			List<VisibleObject> spawned = spawnedBySpawnGroup.getOrDefault(spawn, Collections.emptyList());
			if (spawn.hasPool()) {
				if (!spawn.getTemporarySpawn().canSpawn())
					return;
				Set<Integer> spawnableInstanceIds = new HashSet<>(instanceIds);
				spawned.forEach(o -> spawnableInstanceIds.remove(o.getInstanceId()));
				for (Integer instanceId : spawnableInstanceIds) {
					spawn.resetPoolSpots(instanceId);
					for (int pool = 0; pool < spawn.getPool(); pool++) {
						SpawnTemplate template = spawn.reserveRandomFreePoolSpot(instanceId);
						SpawnEngine.spawnObject(template, instanceId);
					}
				}
			} else {
				for (SpawnTemplate template : spawn.getSpawnTemplates()) {
					if (!template.getTemporarySpawn().canSpawn())
						continue;
					Set<Integer> spawnableInstanceIds = new HashSet<>(instanceIds);
					spawned.stream().filter(o -> o.getSpawn().equals(template)).forEach(o -> spawnableInstanceIds.remove(o.getInstanceId()));
					spawnableInstanceIds.forEach(instanceId -> SpawnEngine.spawnObject(template, instanceId));
				}
			}
		});
	}

	public static void registerSpawned(VisibleObject object) {
		synchronized (LOCK) {
			spawnedObjects.add(object);
		}
	}

	public static void unregisterSpawned(int objectId) {
		synchronized (LOCK) {
			spawnedObjects.removeIf(o -> o.getObjectId() == objectId);
		}
	}

	public static void addSpawnGroup(SpawnGroup spawnGroup, int instanceId) {
		synchronized (LOCK) {
			spawnGroups.computeIfAbsent(spawnGroup, k -> new HashSet<>()).add(instanceId);
		}
	}

	public static void unregister(EventTemplate eventTemplate) {
		synchronized (LOCK) {
			spawnedObjects.removeIf(o -> o.getSpawn().getEventTemplate() == eventTemplate);
			spawnGroups.keySet().removeIf(s -> s.getEventTemplate() == eventTemplate);
		}
	}

	public static void onInstanceDestroy(WorldMapInstance instance) {
		synchronized (LOCK) {
			spawnedObjects.removeIf(o -> instance.equals(o.getWorldMapInstance()));
			spawnGroups.forEach((spawnGroup, instanceIds) -> {
				if (spawnGroup.getWorldId() == instance.getMapId())
					instanceIds.remove(instance.getInstanceId());
			});
		}
	}
}
