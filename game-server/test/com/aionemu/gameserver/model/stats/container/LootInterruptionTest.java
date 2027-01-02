package com.aionemu.gameserver.model.stats.container;

import static com.aionemu.gameserver.model.stats.container.PlayerLifeStats.damageInterruptsLoot;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import com.aionemu.gameserver.controllers.CreatureController;
import com.aionemu.gameserver.controllers.attack.AttackStatus;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.templates.npc.NpcTemplate;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ATTACK_STATUS.LOG;
import com.aionemu.gameserver.network.aion.serverpackets.SM_ATTACK_STATUS.TYPE;
import com.aionemu.gameserver.skillengine.effect.ProcAtkInstantEffect;
import com.aionemu.gameserver.skillengine.effect.SpellAttackInstantEffect;
import com.aionemu.gameserver.skillengine.model.ActivationAttribute;
import com.aionemu.gameserver.skillengine.model.Effect;
import com.aionemu.gameserver.skillengine.model.HopType;
import com.aionemu.gameserver.skillengine.model.SkillTemplate;

class LootInterruptionTest {

	@Test
	void directDamageInterruptsLooting() {
		assertTrue(damageInterruptsLoot(TYPE.REGULAR, false));
		assertTrue(damageInterruptsLoot(TYPE.DAMAGE_MP, false));
		assertTrue(damageInterruptsLoot(TYPE.DELAYDAMAGE, false));
	}

	@Test
	void ticksOnlyInterruptLootingOnDeath() {
		assertFalse(damageInterruptsLoot(TYPE.DAMAGE, false));
		assertTrue(damageInterruptsLoot(TYPE.DAMAGE, true));
	}

	@Test
	void provokedDirectHitsAndInstantProcsShareADisplayCodeButInterruptLootingDifferently() {
		HitRecorder hits = new HitRecorder();
		Effect effect = hits.provokedEffect();
		new SpellAttackInstantEffect().applyEffect(effect);
		assertEquals(TYPE.PROVOKED_HIT, hits.type);
		assertTrue(damageInterruptsLoot(hits.type, false));

		new ProcAtkInstantEffect().applyEffect(effect);
		assertEquals(TYPE.DAMAGE, hits.type);
		assertFalse(damageInterruptsLoot(hits.type, false));
		assertTrue(damageInterruptsLoot(hits.type, true));
	}

	private static class HitRecorder extends CreatureController<Creature> {

		private TYPE type;

		private Effect provokedEffect() {
			Creature target = new Creature(1, this, null, new NpcTemplate(), null) {

				@Override
				public byte getLevel() {
					return 1;
				}
			};
			SkillTemplate skill = new SkillTemplate() {

				@Override
				public ActivationAttribute getActivationAttribute() {
					return ActivationAttribute.PROVOKED;
				}
			};
			return new Effect(target, target, skill, 1);
		}

		@Override
		protected void onAttack(Creature attacker, Effect effect, TYPE type, int damage, boolean notifyAttack, LOG logId, AttackStatus status,
			HopType hopType, Effect criticalProcEffect, boolean criticalHit) {
			this.type = type;
		}
	}
}
