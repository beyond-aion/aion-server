package com.aionemu.gameserver.model.siege;

import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.aionemu.gameserver.model.Race;
import com.aionemu.gameserver.services.SiegeService;

/**
 * Holds and calculates the faction influences based on the fortresses template influence values (which should sum up to 100).<br/>
 * The faction who owns a fortress gets the associated influence value. Based on these values, the global influence rate is then calculated.
 *
 * @author Sarynth, Neon
 */
public class Influence {

	private static volatile Influence instance = new Influence();

	private final Map<Integer, Map<SiegeRace, Integer>> influencesByWorld;
	private final Map<SiegeRace, Integer> globalInfluences;
	private final float elyosInfluenceRate;
	private final float asmoInfluenceRate;
	private final float balaurInfluenceRate;

	private Influence() {
		influencesByWorld = calculateFortressWorldInfluences();
		globalInfluences = calculateGlobalInfluences(influencesByWorld);
		elyosInfluenceRate = getInfluence(SiegeRace.ELYOS) / 100f;
		asmoInfluenceRate = getInfluence(SiegeRace.ASMODIANS) / 100f;
		balaurInfluenceRate = getInfluence(SiegeRace.BALAUR) / 100f;
	}

	/**
	 * @return The result of the last calculation. It never changes, so all its values belong together.
	 */
	public static Influence getInstance() {
		return instance;
	}

	public static synchronized void recalculate() {
		instance = new Influence();
	}

	private static Map<Integer, Map<SiegeRace, Integer>> calculateFortressWorldInfluences() {
		Map<Integer, Map<SiegeRace, Integer>> fortressWorldInfluences = new LinkedHashMap<>();
		for (SiegeLocation sLoc : SiegeService.getInstance().getSiegeLocations().values()) {
			int influence = sLoc.getInfluenceValue();
			if (influence > 0) {
				fortressWorldInfluences.compute(sLoc.getWorldId(), (worldId, influences) -> {
					if (influences == null)
						influences = new EnumMap<>(SiegeRace.class);
					influences.compute(sLoc.getRace(), (k, value) -> value == null ? influence : value + influence);
					return influences;
				});
			}
		}
		return fortressWorldInfluences;
	}

	private static Map<SiegeRace, Integer> calculateGlobalInfluences(Map<Integer, Map<SiegeRace, Integer>> influencesByWorld) {
		if (influencesByWorld.isEmpty())
			return Collections.emptyMap();
		return influencesByWorld.values().stream().flatMap(e -> e.entrySet().stream())
			.collect(Collectors.groupingBy(Map.Entry::getKey, () -> new EnumMap<>(SiegeRace.class), Collectors.summingInt(Map.Entry::getValue)));
	}

	public float getElyosInfluenceRate() {
		return elyosInfluenceRate;
	}

	public float getAsmodianInfluenceRate() {
		return asmoInfluenceRate;
	}

	public float getBalaurInfluenceRate() {
		return balaurInfluenceRate;
	}

	public int getInfluence(SiegeRace race) {
		return globalInfluences.getOrDefault(race, 0);
	}

	public int getInfluence(int worldId, SiegeRace race) {
		return influencesByWorld.getOrDefault(worldId, Collections.emptyMap()).getOrDefault(race, 0);
	}

	public Set<Integer> getInfluenceRelevantWorldIds() {
		return influencesByWorld.keySet();
	}

	/**
	 * @return int containing dmg modifier for disadvantaged race
	 */
	public int getPvpRaceBonusRatio(Race attRace) {
		return switch (attRace) {
			case ASMODIANS -> calculatePvpRaceBonusRatio(getAsmodianInfluenceRate(), getElyosInfluenceRate());
			case ELYOS -> calculatePvpRaceBonusRatio(getElyosInfluenceRate(), getAsmodianInfluenceRate());
			default -> 0;
		};
	}

	private int calculatePvpRaceBonusRatio(float ownInfluence, float enemyInfluence) {
		if (enemyInfluence >= 0.81f && ownInfluence <= 0.10f)
			return 200;
		else if (enemyInfluence >= 0.81f || (enemyInfluence >= 0.71f && ownInfluence <= 0.10f))
			return 150;
		else if (enemyInfluence >= 0.71f)
			return 100;
		return 0;
	}
}
