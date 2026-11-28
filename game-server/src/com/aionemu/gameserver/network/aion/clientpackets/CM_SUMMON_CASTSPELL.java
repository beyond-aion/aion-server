package com.aionemu.gameserver.network.aion.clientpackets;

import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aionemu.gameserver.dataholders.DataManager;
import com.aionemu.gameserver.model.gameobjects.Creature;
import com.aionemu.gameserver.model.gameobjects.Summon;
import com.aionemu.gameserver.model.gameobjects.VisibleObject;
import com.aionemu.gameserver.model.gameobjects.player.Player;
import com.aionemu.gameserver.model.summons.SkillOrder;
import com.aionemu.gameserver.model.templates.npcskill.NpcSkillTemplate;
import com.aionemu.gameserver.network.aion.AionClientPacket;
import com.aionemu.gameserver.network.aion.AionConnection.State;
import com.aionemu.gameserver.network.aion.serverpackets.SM_SYSTEM_MESSAGE;
import com.aionemu.gameserver.utils.audit.AuditLogger;

/**
 * @author ATracer, KID
 */
public class CM_SUMMON_CASTSPELL extends AionClientPacket {

	private static final Logger log = LoggerFactory.getLogger(CM_SUMMON_CASTSPELL.class);
	/** Hard ceiling of the hit time, the corridor in Skill.updateHitTime bounds it further */
	private static final int MAX_HIT_TIME_MILLIS = 20000;

	private int summonObjId;
	private int targetObjId;
	private int skillId;
	private int skillLvl;
	private int hitTime;

	public CM_SUMMON_CASTSPELL(int opcode, Set<State> validStates) {
		super(opcode, validStates);
	}

	@Override
	protected void readImpl() {
		summonObjId = readD();
		skillId = readUH();
		skillLvl = readUC();
		targetObjId = readD();
		hitTime = Math.clamp(Math.round(readF() * 1000), 0, MAX_HIT_TIME_MILLIS);
	}

	@Override
	protected void runImpl() {
		Player player = getConnection().getActivePlayer();

		Creature summonOrMercenary = player.getSummonOrMercenary(summonObjId);
		if (summonOrMercenary == null || summonOrMercenary instanceof Summon summon && !summon.isPet()) {
			sendPacket(SM_SYSTEM_MESSAGE.STR_SKILL_NOT_NEED_PET());
			return;
		}

		Creature target;
		if (targetObjId != summonOrMercenary.getObjectId()) {
			VisibleObject obj = summonOrMercenary.getKnownList().getObject(targetObjId);
			if (obj instanceof Creature) {
				target = (Creature) obj;
			} else { // null or not a creature (attack should be client restricted)
				if (obj != null) // may be null due to lags while the target runs out of sight
					AuditLogger.log(player, "tried to cast a summon spell on a wrong target: " + obj);
				return;
			}
		} else {
			target = summonOrMercenary;
		}

		if (summonOrMercenary instanceof Summon summon) {
			final SkillOrder order = summon.retrieveNextSkillOrder();
			if (order != null && order.getTarget().equals(target)) {
				if (order.getSkillId() != skillId || order.getSkillLevel() != skillLvl)
					log.warn("{} used summon order with a different skill: skillId {}->{}; skillLvl {}->{}", player, skillId, order.getSkillId(), skillLvl,
						order.getSkillLevel());
				summon.getController().useSkill(order, hitTime);
			}
		} else {
			int npcId = summonOrMercenary.getObjectTemplate().getTemplateId();
			if (!DataManager.PET_SKILL_DATA.petHasSkill(npcId, skillId)) {
				AuditLogger.log(player, "tried to use invalid mercenary skill " + skillId);
				return;
			}
			int mercenarySkillLevel = findMercenarySkillLevel(npcId, skillId);
			if (skillLvl != mercenarySkillLevel) {
				AuditLogger.log(player, "tried to use mercenary skill " + skillId + " at level " + skillLvl + " instead of " + mercenarySkillLevel);
				return;
			}
			summonOrMercenary.setTarget(target);
			summonOrMercenary.getController().useSkill(skillId, mercenarySkillLevel, hitTime);
		}
	}

	/**
	 * @return The level of the skill in the mercenary's own skill list, which is the only level its client may cast it at, or 0 if the list lacks it
	 */
	private static int findMercenarySkillLevel(int npcId, int skillId) {
		for (NpcSkillTemplate skill : DataManager.NPC_SKILL_DATA.getNpcSkillTemplates(npcId)) {
			if (skill.getSkillId() == skillId)
				return skill.getSkillLevel();
		}
		return 0;
	}
}
