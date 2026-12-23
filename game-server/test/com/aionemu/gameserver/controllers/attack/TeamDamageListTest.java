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
import com.aionemu.gameserver.model.account.Account;
import com.aionemu.gameserver.model.account.PlayerAccountData;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Npc;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.gameobjects.player.PlayerAppearance;
import com.aionemu.gameserver.model.gameobjects.player.PlayerCommonData;
import com.aionemu.gameserver.model.team.group.PlayerGroup;
import com.aionemu.gameserver.model.templates.npc.NpcTemplate;

import sun.reflect.ReflectionFactory;

/**
 * Pins which damage counts for the reward shares.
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
		assertSame(second, list.getMostDamageByTeam(group).getAttacker());
		// the total damage and the first attacker don't depend on who can be rewarded
		assertEquals(1000, list.getTotalDamage());
		assertSame(group, list.getFirstDamage().getAttacker());
		assertEquals(800, list.getMostDamage().getDamage());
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
		PlayerCommonData pcd = new PlayerCommonData(id);
		pcd.setName("P" + id);
		pcd.setRace(Race.ELYOS);
		pcd.setPlayerClass(PlayerClass.GLADIATOR);
		return new Player(new PlayerAccountData(pcd, new PlayerAppearance()), new Account(1));
	}
}
