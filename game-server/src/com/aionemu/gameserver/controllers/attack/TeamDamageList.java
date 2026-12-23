package com.aionemu.gameserver.controllers.attack;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import com.aionemu.gameserver.model.gameobjects.AionObject;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.team.TemporaryPlayerTeam;

/**
 * List of combined creature damages, grouped by the team they belong to (if present).
 */
public class TeamDamageList {

	private final Map<AionObject, DamageInfo<AionObject>> damageByCreatureOrTeam = new HashMap<>();
	private final Map<TemporaryPlayerTeam<?>, List<DamageInfo<Player>>> memberDamagesByTeam = new HashMap<>();
	private final int contributedDamage;

	@SuppressWarnings("unchecked")
	TeamDamageList(DamageList damageList) {
		contributedDamage = damageList.getContributedDamage();
		for (DamageInfo<? extends Creature> damageInfo : damageList.getCreatureDamages()) {
			AionObject creatureOrTeam = damageInfo.getAttacker();
			TemporaryPlayerTeam<?> team = creatureOrTeam instanceof Player player ? player.getCurrentTeam() : null;
			if (team != null) {
				creatureOrTeam = team;
				memberDamagesByTeam.computeIfAbsent(team, _ -> new ArrayList<>()).add((DamageInfo<Player>) damageInfo);
			}
			damageByCreatureOrTeam.computeIfAbsent(creatureOrTeam, DamageInfo::new).addDamage(damageInfo.getDamage(), damageInfo.getFirstDamageTime());
		}
	}

	public Collection<DamageInfo<AionObject>> getCreatureOrTeamDamages() {
		return damageByCreatureOrTeam.values();
	}

	public DamageInfo<AionObject> getMostDamage() {
		return damageByCreatureOrTeam.values().stream().max(Comparator.comparingInt(DamageInfo::getDamage)).orElse(null);
	}

	/**
	 * @return The creature or team that dealt damage first.
	 */
	public DamageInfo<AionObject> getFirstDamage() {
		return damageByCreatureOrTeam.values().stream().min(Comparator.comparingLong(DamageInfo::getFirstDamageTime)).orElse(null);
	}

	public DamageInfo<Player> getMostDamageByTeam(TemporaryPlayerTeam<?> team) {
		return memberDamagesByTeam.getOrDefault(team, List.of()).stream().max(Comparator.comparingInt(DamageInfo::getDamage)).orElse(null);
	}

	/**
	 * @return The damage dealt by the members of the team that match the filter.
	 */
	public int getDamageByTeam(TemporaryPlayerTeam<?> team, Predicate<Player> memberFilter) {
		return memberDamagesByTeam.getOrDefault(team, List.of()).stream().filter(info -> memberFilter.test(info.getAttacker()))
			.mapToInt(DamageInfo::getDamage).sum();
	}

	public int getTotalDamage() {
		return damageByCreatureOrTeam.values().stream().mapToInt(DamageInfo::getDamage).sum();
	}

	/**
	 * @see DamageList#getContributedDamage()
	 */
	public int getContributedDamage() {
		return contributedDamage;
	}
}
