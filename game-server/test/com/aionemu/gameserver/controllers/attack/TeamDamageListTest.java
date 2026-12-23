package com.aionemu.gameserver.controllers.attack;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Field;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.configs.main.GSConfig;
import com.aionemu.gameserver.model.PlayerClass;
import com.aionemu.gameserver.model.Race;
import com.aionemu.gameserver.model.TribeClass;
import com.aionemu.gameserver.model.account.Account;
import com.aionemu.gameserver.model.account.PlayerAccountData;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.player.PlayerAppearance;
import com.aionemu.gameserver.model.gameobjects.player.PlayerCommonData;
import com.aionemu.gameserver.model.team.alliance.PlayerAlliance;
import com.aionemu.gameserver.model.team.alliance.PlayerAllianceGroup;
import com.aionemu.gameserver.model.team.group.PlayerGroup;
import com.aionemu.gameserver.model.team.league.League;
import com.aionemu.gameserver.model.templates.npc.NpcTemplate;

import sun.reflect.ReflectionFactory;

/**
 * Pins which damage counts for the reward shares and who wins the loot.
 */
class TeamDamageListTest {

	@BeforeAll
	static void initConfig() {
		GSConfig.TIME_ZONE_ID = ZoneId.of("UTC");
	}

	@Test
	void testDamageOfExcludedMembersIsLostForTheTeam() {
		Player first = player(1), second = player(2), solo = player(3);
		PlayerGroup group = group();
		first.setPlayerGroup(group);
		second.setPlayerGroup(group);
		TeamDamageList list = damages(damage(first, 300, 1_000), damage(second, 500, 2_000), damage(solo, 200, 3_000)).toTeamDamages();

		assertEquals(800, list.getDamageByTeam(group, _ -> true));
		assertEquals(500, list.getDamageByTeam(group, player -> player != first));
		assertEquals(0, list.getDamageByTeam(group, _ -> false));
		// the total damage and the first attacker don't depend on who can be rewarded
		assertEquals(1000, list.getTotalDamage());
		assertSame(group, list.getFirstDamage().getAttacker());
	}

	@Test
	void testIgnoredNpcDamageDoesNotReduceTheShares() {
		Player player = player(1);
		DamageList mixed = damages(damage(player, 300, 1_000), damage(npc(true), 500, 2_000), damage(npc(false), 100, 3_000));
		assertEquals(900, mixed.getTotalDamage());
		assertEquals(400, mixed.getContributedDamage());
		assertEquals(400, mixed.toTeamDamages().getContributedDamage());
		// the damage counts if there is no other
		assertEquals(500, damages(damage(npc(true), 500, 1_000)).getContributedDamage());
	}

	@Test
	void testLeagueWinsTheLootWithTheDamageOfAllItsAlliances() {
		Player first = player(1), second = player(2), other = player(3);
		League league = instantiate(League.class);
		joinAlliance(first, league);
		joinAlliance(second, league);
		joinAlliance(other, null);
		DamageList list = damages(damage(first, 300, 2_000), damage(second, 310, 3_000), damage(other, 400, 1_000));
		assertSame(league, list.findLootWinner(0.1f, _ -> true));
		assertSame(second, list.getMostDamagePlayer(List.of(first, second)));
		assertNull(list.getMostDamagePlayer(List.of(player(4))));
	}

	@Test
	void testFirstAttackerIsPreferredForTheLoot() {
		Player first = player(1), second = player(2);
		DamageList list = damages(damage(first, 480, 1_000), damage(second, 520, 2_000));
		assertSame(first, list.findLootWinner(0.1f, _ -> true));
		assertSame(second, list.findLootWinner(0, _ -> true));
		// the damage of a dead player doesn't count, but the first attack does
		assertSame(second, list.findLootWinner(0.1f, player -> player != first));
		assertSame(first, damages(damage(first, 480, 1_000)).findLootWinner(0.1f, _ -> false));
		assertNull(damages(damage(first, 480, 1_000)).findLootWinner(0, _ -> false));
	}

	@Test
	void testLootGoesToTheRaceWithTheMostDamage() {
		Player first = player(1), second = player(2), asmodian = player(3, Race.ASMODIANS);
		DamageList list = damages(damage(first, 300, 2_000), damage(second, 250, 3_000), damage(asmodian, 450, 1_000));
		assertSame(first, list.findLootWinner(0, _ -> true));
	}

	@Test
	void testNpcsCanPreventLoot() {
		Player player = player(1);
		assertSame(player, damages(damage(player, 500, 1_000), damage(npc(TribeClass.GUARD), 499, 2_000)).findLootWinner(0, _ -> true));
		assertNull(damages(damage(player, 500, 1_000), damage(npc(TribeClass.GUARD), 500, 2_000)).findLootWinner(0, _ -> true));
		assertNull(damages(damage(player, 500, 1_000), damage(npc(TribeClass.MONSTER), 501, 2_000)).findLootWinner(0, _ -> true));
		assertSame(player, damages(damage(player, 500, 1_000), damage(npc(TribeClass.GUARD_DARK), 499, 2_000)).findLootWinner(0, _ -> true));
	}

	@Test
	void testKillerIsTheBestPlayerOfTheWinningRace() {
		// the race wins even if another race has the best player
		Player first = player(1), second = player(2), asmodian = player(3, Race.ASMODIANS);
		assertSame(first, damages(damage(first, 300, 2_000), damage(second, 250, 3_000), damage(asmodian, 450, 1_000)).findKiller(0, _ -> true));

		// the team gets the loot, but the best single player is the killer
		PlayerGroup group = group();
		first.setPlayerGroup(group);
		second.setPlayerGroup(group);
		Player solo = player(4);
		DamageList list = damages(damage(first, 300, 1_000), damage(second, 250, 2_000), damage(solo, 400, 3_000));
		assertSame(group, list.findLootWinner(0, _ -> true));
		assertSame(solo, list.findKiller(0, _ -> true));

		Npc guard = npc(TribeClass.GUARD), monster = npc(TribeClass.MONSTER);
		assertSame(guard, damages(damage(solo, 400, 1_000), damage(guard, 400, 2_000)).findKiller(0, _ -> true));
		assertSame(monster, damages(damage(solo, 400, 1_000), damage(monster, 401, 2_000)).findKiller(0, _ -> true));
		assertNull(damages().findKiller(0, _ -> true));
	}

	private static void joinAlliance(Player player, League league) {
		PlayerAlliance alliance = instantiate(PlayerAlliance.class);
		alliance.setLeague(league);
		PlayerAllianceGroup group = instantiate(PlayerAllianceGroup.class);
		set(PlayerAllianceGroup.class, group, "alliance", alliance);
		player.setPlayerAllianceGroup(group);
	}

	private static Npc npc(TribeClass baseTribe) {
		TestNpc npc = instantiate(TestNpc.class);
		npc.baseTribe = baseTribe;
		return npc;
	}

	private static class TestNpc extends Npc {

		private TribeClass baseTribe;

		private TestNpc() {
			super(null, null, null);
		}

		@Override
		public TribeClass getBaseTribe() {
			return baseTribe;
		}
	}

	private static DamageInfo<Creature> damage(Creature attacker, int damage, long firstDamageTime) {
		DamageInfo<Creature> info = new DamageInfo<>(attacker);
		info.addDamage(damage, firstDamageTime);
		return info;
	}

	@SafeVarargs
	private static DamageList damages(DamageInfo<Creature>... damages) {
		return new DamageList(List.of(), null, 0, 0) {

			@Override
			public Collection<DamageInfo<Creature>> getCreatureDamages() {
				return List.of(damages);
			}
		};
	}

	/**
	 * The constructor of a group takes an id from the database, so it is bypassed.
	 */
	private static PlayerGroup group() {
		return instantiate(PlayerGroup.class);
	}

	private static Npc npc(boolean ignoreContribution) {
		NpcTemplate template = new NpcTemplate();
		set(NpcTemplate.class, template, "ignoreContribution", ignoreContribution);
		Npc npc = instantiate(Npc.class);
		set(VisibleObject.class, npc, "objectTemplate", template);
		return npc;
	}

	private static <T> T instantiate(Class<T> type) {
		try {
			return type.cast(ReflectionFactory.getReflectionFactory().newConstructorForSerialization(type, Object.class.getConstructor()).newInstance());
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	private static void set(Class<?> type, Object object, String name, Object value) {
		try {
			Field field = type.getDeclaredField(name);
			field.setAccessible(true);
			field.set(object, value);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	private static Player player(int id) {
		return player(id, Race.ELYOS);
	}

	private static Player player(int id, Race race) {
		PlayerCommonData pcd = new PlayerCommonData(id);
		pcd.setName("P" + id);
		pcd.setRace(race);
		pcd.setPlayerClass(PlayerClass.GLADIATOR);
		return new Player(new PlayerAccountData(pcd, new PlayerAppearance()), new Account(1));
	}
}
