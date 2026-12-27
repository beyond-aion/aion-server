package com.aionemu.gameserver.network.aion.serverpackets;

import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.network.aion.AionConnection;
import com.aionemu.gameserver.network.aion.AionServerPacket;

/**
 * @author alexa026, ATracer, kecimis
 */
public class SM_ATTACK_STATUS extends AionServerPacket {

	private static final int CRITICAL_DISPLAY_CODE = 12;

	private final int objectId;
	private final TYPE type;
	private final int skillId;
	private final int value;
	private final int hpOrMpPercentage;
	private final int logId;
	private final boolean criticalHit;

	public static enum TYPE {
		// missing
		TYPE1(1),
		TYPE2(2),
		TYPE9(9),
		TYPE11(11),
		TYPE12(12),
		TYPE14(14),
		TYPE25(25),

		NATURAL_HP(3),
		USED_HP(4), // when skill uses hp as cost parameter
		REGULAR(5),
		ABSORBED_HP(6),
		DAMAGE(7), // periodic damage and ProcAtkInstant
		PROVOKED_HIT(7), // direct hits use the same display code but interrupt looting
		HP(7),
		PROTECTDMG(8),
		DELAYDAMAGE(10),
		DROWNING(12),
		HPAFTERRES(13), // when setting hp after resurrection, TODO implement
		MAGICCOUNTERATK(15),
		DISPELBUFFCOUNTERATK(16), // TODO implement
		FALL_DAMAGE(17),
		DOOR_REPAIR(18),
		HEAL_MP(19),
		DAMAGE_MP(20),
		ABSORBED_MP(20),
		MP(21),
		NATURAL_MP(22),
		USED_MP(23), // when skill uses mp as cost parameter
		FP_RINGS(24),
		FP_DAMAGE_INSTANT(24),
		FP(26),
		FP_DAMAGE(26),
		NATURAL_FP(27),
		DELAYED_FP_DAMAGE(28);

		private int value;

		private TYPE(int value) {
			this.value = value;
		}

		public int getValue() {
			return this.value;
		}

	}

	public static enum LOG {

		SPELLATK(1),
		HEAL(3),
		MPHEAL(4),
		CASEHEAL(21),
		SKILLLATKDRAININSTANT(23),
		SPELLATKDRAININSTANT(24),
		POISON(25),
		BLEED(26),
		PROCATKINSTANT(93), // changed in 4.5
		DELAYEDSPELLATKINSTANT(97), // changed in 4.5
		MAGICCOUNTERATK(112),
		// 119 unk
		// 131 unk
		SPELLATKDRAIN(132), // changed in 4.5
		FPHEAL(134), // changed in 4.5
		FPATTACK(137),
		MPATTACK(141),
		REGULAR(191); // 4.8

		private int value;

		private LOG(int value) {
			this.value = value;
		}

		public int getValue() {
			return this.value;
		}
	}

	/**
	 * Calculates the percentage only once instead of for each receiver, because calculating the max HP or MP applies all stat modifiers.
	 */
	public SM_ATTACK_STATUS(Creature creature, TYPE type, int skillId, int value, LOG log, boolean criticalHit) {
		this.objectId = creature.getObjectId();
		this.type = type;
		this.skillId = skillId;
		this.value = switch (type) {
			case DAMAGE, PROVOKED_HIT, DELAYDAMAGE, FALL_DAMAGE, FP_DAMAGE, FP_DAMAGE_INSTANT, DELAYED_FP_DAMAGE, MAGICCOUNTERATK, DISPELBUFFCOUNTERATK,
				USED_HP, DROWNING, USED_MP, DAMAGE_MP -> -value;
			default -> value;
		};
		this.hpOrMpPercentage = switch (type) {
			case USED_MP, DAMAGE_MP, MP, NATURAL_MP, HEAL_MP, ABSORBED_MP -> creature.getLifeStats().getMpPercentage();
			default -> creature.getLifeStats().getHpPercentage();
		};
		this.logId = log.getValue();
		this.criticalHit = criticalHit;
	}

	public SM_ATTACK_STATUS(Creature creature, TYPE type, int skillId, int value, LOG log) {
		this(creature, type, skillId, value, log, false);
	}

	public SM_ATTACK_STATUS(Creature creature, TYPE type, int skillId, int value) {
		this(creature, type, skillId, value, LOG.REGULAR);
	}

	public SM_ATTACK_STATUS(Creature creature, int value) {
		this(creature, TYPE.REGULAR, 0, value, LOG.REGULAR);
	}

	@Override
	protected void writeImpl(AionConnection con) {
		writeD(objectId);
		writeD(value);
		writeC(type.getValue());
		writeC(hpOrMpPercentage);
		writeH(skillId);
		writeC(logId);
		writeC(criticalHit ? CRITICAL_DISPLAY_CODE : 0);
	}
}
